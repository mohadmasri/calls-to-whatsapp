package com.masri.calllogwa;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Self-update from GitHub Releases. The latest release carries version.json and the APK;
 * "releases/latest/download/<file>" always points at the newest one.
 */
public class Updater {
    static final String BASE = "https://github.com/mohadmasri/calls-to-whatsapp/releases/latest/download/";
    static final String VERSION_URL = BASE + "version.json";
    static final String APK_URL = BASE + "CallsToWhatsApp.apk";

    private static boolean running;

    public static long currentVersion(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode();
        } catch (Exception e) {
            return 0;
        }
    }

    /** Checks for a newer version; installs it straight away. manual = user asked, so report "up to date"/errors. */
    public static void check(Activity a, boolean manual) {
        if (running) return;
        running = true;
        Handler ui = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                String body = new String(get(VERSION_URL), "UTF-8").replace("﻿", "").trim();
                JSONObject v = new JSONObject(body);
                long latest = v.getLong("versionCode");
                String name = v.optString("versionName", String.valueOf(latest));
                if (latest <= currentVersion(a)) {
                    running = false;
                    if (manual) ui.post(() -> toast(a, "You have the latest version"));
                    return;
                }
                if (!a.getPackageManager().canRequestPackageInstalls()) {
                    running = false;
                    ui.post(() -> askInstallPermission(a, name));
                    return;
                }
                ui.post(() -> toast(a, "Updating to version " + name + "…"));
                install(a);
            } catch (Exception e) {
                if (manual) ui.post(() -> toast(a, "Update check failed: " + e.getMessage()));
            }
            running = false;
        }).start();
    }

    private static void askInstallPermission(Activity a, String name) {
        new AlertDialog.Builder(a)
                .setTitle("Update " + name + " is ready")
                .setMessage("One-time step: allow this app to install its own updates. "
                        + "Switch on \"Allow from this source\", then come back.")
                .setPositiveButton("Open settings", (d, w) -> a.startActivity(
                        new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + a.getPackageName()))))
                .setNegativeButton("Later", null)
                .show();
    }

    private static void install(Context c) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = pi.createSession(p);
        PackageInstaller.Session s = pi.openSession(id);
        try {
            HttpURLConnection conn = open(APK_URL);
            try (InputStream in = conn.getInputStream();
                 OutputStream out = s.openWrite("app.apk", 0, -1)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            } finally {
                conn.disconnect();
            }
            Intent done = new Intent(c, Result.class);
            PendingIntent pend = PendingIntent.getBroadcast(c, id, done,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            s.commit(pend.getIntentSender());
        } catch (Exception e) {
            s.abandon();
            throw e;
        } finally {
            s.close();
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        // GitHub answers with redirects to its download host; follow them by hand to be safe.
        for (int i = 0; i < 5; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                url = c.getHeaderField("Location");
                c.disconnect();
                continue;
            }
            if (code != 200) throw new Exception("HTTP " + code);
            return c;
        }
        throw new Exception("Too many redirects");
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection c = open(url + "?t=" + System.currentTimeMillis());
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    private static void toast(Context c, String m) { Toast.makeText(c, m, Toast.LENGTH_LONG).show(); }

    /** Gets the installer's answer; if Android wants a tap to confirm, shows its screen. */
    public static class Result extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(confirm);
                }
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Toast.makeText(c, "Update failed: " + msg, Toast.LENGTH_LONG).show();
            }
        }
    }
}
