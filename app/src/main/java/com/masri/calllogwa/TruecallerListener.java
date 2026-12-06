package com.masri.calllogwa;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads only Truecaller's notifications and saves caller names found in them. */
public class TruecallerListener extends NotificationListenerService {
    private static final Pattern PHONE = Pattern.compile("\\+?\\d[\\d\\s\\-()]{6,}\\d");
    private static final Pattern PREFIX = Pattern.compile(
            "^(missed call|incoming call|ongoing call|call|calling|caller)( from)?\\s*[:\\-]?\\s*",
            Pattern.CASE_INSENSITIVE);

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || !sbn.getPackageName().startsWith("com.truecaller")) return;
        Bundle x = sbn.getNotification().extras;
        String title = str(x, Notification.EXTRA_TITLE);
        String text = str(x, Notification.EXTRA_TEXT);
        String big = str(x, Notification.EXTRA_BIG_TEXT);
        String sub = str(x, Notification.EXTRA_SUB_TEXT);

        NameStore store = new NameStore(this);
        String time = new SimpleDateFormat("dd MMM HH:mm:ss", Locale.US).format(new Date(sbn.getPostTime()));
        store.log(time + "\ntitle: " + title + "\ntext: " + text
                + (big.isEmpty() || big.equals(text) ? "" : "\nbig: " + big)
                + (sub.isEmpty() ? "" : "\nsub: " + sub));

        String all = title + "\n" + text + "\n" + big + "\n" + sub;
        String name = pickName(title);
        if (name == null) name = pickName(text);
        if (name == null) return;

        Matcher m = PHONE.matcher(all);
        if (m.find()) store.putForNumber(m.group(), name);
        else store.putRecent(sbn.getPostTime(), name);
    }

    /** A line that looks like a person/business name, not a number or an app message. */
    private static String pickName(String s) {
        if (s == null) return null;
        s = PREFIX.matcher(s.trim()).replaceFirst("");
        s = PHONE.matcher(s).replaceAll("").replaceAll("[\\s·•|,:-]+$", "").trim();
        if (s.length() < 2 || s.length() > 60) return null;
        if (!s.matches(".*\\p{L}.*")) return null;
        String l = s.toLowerCase(Locale.ROOT);
        String[] junk = {"truecaller", "unknown", "private number", "spam", "missed call", "missed calls",
                "incoming call", "ongoing call", "new message", "messages", "sms", "backup",
                "update", "premium", "who viewed", "caller id", "is running", "tap to"};
        for (String j : junk) if (l.contains(j)) return null;
        return s;
    }

    private static String str(Bundle b, String k) {
        CharSequence c = b == null ? null : b.getCharSequence(k);
        return c == null ? "" : c.toString().trim();
    }
}
