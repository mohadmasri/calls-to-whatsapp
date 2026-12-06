package com.masri.calllogwa;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.CallLog;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ = 1;
    private static final int MAX_CALLS = 1000;

    static class Call {
        String number, name;
        String tcName; // from Truecaller notifications, only when not a contact
        int type;
        long date, duration;
    }

    private final List<Call> all = new ArrayList<>();
    private final List<Call> shown = new ArrayList<>();
    private CallAdapter adapter;
    private EditText search;
    private TextView empty;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        search = new EditText(this);
        search.setHint("Search name or number");
        search.setSingleLine(true);
        search.setPadding(dp(16), dp(12), dp(16), dp(12));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) {}
            public void afterTextChanged(Editable e) { filter(); }
        });
        root.addView(search, new LinearLayout.LayoutParams(-1, -2));

        empty = new TextView(this);
        empty.setPadding(dp(24), dp(24), dp(24), dp(24));
        empty.setGravity(Gravity.CENTER);
        root.addView(empty, new LinearLayout.LayoutParams(-1, -2));

        ListView list = new ListView(this);
        adapter = new CallAdapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        setContentView(root);
        Updater.check(this, false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            load();
        } else {
            empty.setText("Allow access to your call log to see your calls.");
            empty.setVisibility(View.VISIBLE);
            requestPermissions(new String[]{Manifest.permission.READ_CALL_LOG}, REQ);
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (req == REQ && r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) load();
    }

    private void load() {
        all.clear();
        NameStore store = new NameStore(this);
        String[] cols = {CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE,
                CallLog.Calls.DATE, CallLog.Calls.DURATION};
        try (Cursor c = getContentResolver().query(CallLog.Calls.CONTENT_URI, cols, null, null,
                CallLog.Calls.DATE + " DESC")) {
            while (c != null && c.moveToNext() && all.size() < MAX_CALLS) {
                Call k = new Call();
                k.number = c.getString(0);
                k.name = c.getString(1);
                k.type = c.getInt(2);
                k.date = c.getLong(3);
                k.duration = c.getLong(4);
                if (k.number == null || k.number.isEmpty()) continue;
                if (k.name == null || k.name.isEmpty()) {
                    k.tcName = store.forNumber(k.number);
                    if (k.tcName == null && k.type != CallLog.Calls.OUTGOING_TYPE) {
                        k.tcName = store.forCallTime(k.date, k.duration);
                        if (k.tcName != null) store.putForNumber(k.number, k.tcName);
                    }
                }
                all.add(k);
            }
        } catch (SecurityException e) {
            empty.setText("No permission to read the call log.");
        }
        filter();
    }

    private void filter() {
        String q = search.getText().toString().trim().toLowerCase();
        String qDigits = q.replaceAll("[^0-9]", "");
        shown.clear();
        for (Call k : all) {
            if (q.isEmpty()
                    || (k.name != null && k.name.toLowerCase().contains(q))
                    || (k.tcName != null && k.tcName.toLowerCase().contains(q))
                    || (!qDigits.isEmpty() && k.number.replaceAll("[^0-9]", "").contains(qDigits))) {
                shown.add(k);
            }
        }
        adapter.notifyDataSetChanged();
        if (shown.isEmpty() && !all.isEmpty()) {
            empty.setText("No matches.");
            empty.setVisibility(View.VISIBLE);
        } else if (all.isEmpty()) {
            empty.setText("No calls found.");
            empty.setVisibility(View.VISIBLE);
        } else {
            empty.setVisibility(View.GONE);
        }
    }

    /** Turns a local number (e.g. 0791234567) into international digits (962791234567). */
    private String toWhatsAppNumber(String raw) {
        String cc = prefs.getString("cc", "962");
        String n = raw.replaceAll("[^0-9+]", "");
        if (n.startsWith("+")) return n.substring(1);
        if (n.startsWith("00")) return n.substring(2);
        if (n.startsWith("0")) return cc + n.substring(1);
        if (n.startsWith(cc)) return n;
        return cc + n;
    }

    private void openWhatsApp(String raw) {
        String num = toWhatsAppNumber(raw);
        Uri uri = Uri.parse("https://api.whatsapp.com/send?phone=" + num);
        for (String pkg : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri).setPackage(pkg));
                return;
            } catch (ActivityNotFoundException ignored) { }
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + num)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "WhatsApp is not installed", Toast.LENGTH_SHORT).show();
        }
    }

    /** Opens the number's page on truecaller.com, e.g. /search/jo/791234567. */
    private void openTruecallerSearch(String raw) {
        String cc = prefs.getString("cc", "962");
        String intl = toWhatsAppNumber(raw);
        String national = intl.startsWith(cc) ? intl.substring(cc.length()) : intl;
        String region = prefs.getString("region", "jo");
        Uri uri = Uri.parse("https://www.truecaller.com/search/" + region + "/" + national);
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean listenerEnabled() {
        String s = android.provider.Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    @Override
    public boolean onCreateOptionsMenu(Menu m) {
        m.add(0, 1, 0, "Refresh");
        m.add(0, 3, 0, "Truecaller names: turn on/off");
        m.add(0, 4, 0, "Truecaller log");
        m.add(0, 2, 0, "Country code");
        String ver = "";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        m.add(0, 5, 0, "Check for updates (v" + ver + ")");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == 1) { load(); return true; }
        if (item.getItemId() == 5) { Updater.check(this, true); return true; }
        if (item.getItemId() == 3) {
            new AlertDialog.Builder(this)
                    .setTitle("Names from Truecaller")
                    .setMessage((listenerEnabled() ? "Status: ON\n\n" : "Status: OFF\n\n")
                            + "This app reads only Truecaller's notifications and saves caller names on this phone. "
                            + "On the next screen, find \"Calls → WhatsApp\" and switch it on (or off).\n\n"
                            + "It works for calls from now on, when Truecaller shows a notification with the name.")
                    .setPositiveButton("Open settings", (d, w) -> startActivity(
                            new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)))
                    .setNegativeButton("Close", null)
                    .show();
            return true;
        }
        if (item.getItemId() == 4) {
            TextView t = new TextView(this);
            t.setText(new NameStore(this).readLog());
            t.setTextIsSelectable(true);
            t.setPadding(dp(20), dp(12), dp(20), dp(12));
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.addView(t);
            new AlertDialog.Builder(this)
                    .setTitle("Last Truecaller notifications")
                    .setView(sv)
                    .setPositiveButton("Close", null)
                    .show();
            return true;
        }
        if (item.getItemId() == 2) {
            EditText in = new EditText(this);
            in.setInputType(InputType.TYPE_CLASS_NUMBER);
            in.setText(prefs.getString("cc", "962"));
            new AlertDialog.Builder(this)
                    .setTitle("Country code for local numbers")
                    .setMessage("Numbers starting with 0 get this code instead of the 0 (Jordan = 962).")
                    .setView(in)
                    .setPositiveButton("Save", (d, w) -> {
                        String v = in.getText().toString().replaceAll("[^0-9]", "");
                        if (!v.isEmpty()) prefs.edit().putString("cc", v).apply();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    class CallAdapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                h = new Holder();
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(10), dp(12), dp(10));

                h.icon = new TextView(MainActivity.this);
                h.icon.setTextSize(20);
                h.icon.setWidth(dp(32));
                row.addView(h.icon);

                LinearLayout text = new LinearLayout(MainActivity.this);
                text.setOrientation(LinearLayout.VERTICAL);
                h.title = new TextView(MainActivity.this);
                h.title.setTextSize(16);
                h.title.setTypeface(null, Typeface.BOLD);
                h.title.setTextColor(Color.parseColor("#202124"));
                h.sub = new TextView(MainActivity.this);
                h.sub.setTextSize(13);
                text.addView(h.title);
                text.addView(h.sub);
                row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));

                h.tc = new Button(MainActivity.this);
                h.tc.setText("🔍");
                h.tc.setTextSize(16);
                h.tc.setFocusable(false);
                h.tc.setPadding(0, 0, 0, 0);
                GradientDrawable tcBg = new GradientDrawable();
                tcBg.setColor(Color.parseColor("#E8F0FE"));
                tcBg.setCornerRadius(dp(20));
                h.tc.setBackground(tcBg);
                LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(dp(40), dp(40));
                tcLp.setMarginEnd(dp(8));
                row.addView(h.tc, tcLp);

                h.wa = new Button(MainActivity.this);
                h.wa.setText("WhatsApp");
                h.wa.setAllCaps(false);
                h.wa.setTextColor(Color.WHITE);
                h.wa.setFocusable(false);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#25D366"));
                bg.setCornerRadius(dp(20));
                h.wa.setBackground(bg);
                h.wa.setPadding(dp(14), 0, dp(14), 0);
                row.addView(h.wa, new LinearLayout.LayoutParams(-2, dp(40)));

                v = row;
                v.setTag(h);
            } else {
                h = (Holder) v.getTag();
            }

            Call k = shown.get(i);
            String icon; int color;
            switch (k.type) {
                case CallLog.Calls.INCOMING_TYPE: icon = "↙"; color = Color.parseColor("#1a73e8"); break;
                case CallLog.Calls.OUTGOING_TYPE: icon = "↗"; color = Color.parseColor("#188038"); break;
                case CallLog.Calls.MISSED_TYPE: icon = "✕"; color = Color.parseColor("#d93025"); break;
                case CallLog.Calls.REJECTED_TYPE: icon = "⊘"; color = Color.parseColor("#d93025"); break;
                default: icon = "•"; color = Color.GRAY;
            }
            h.icon.setText(icon);
            h.icon.setTextColor(color);

            boolean contact = k.name != null && !k.name.isEmpty();
            boolean hasName = contact || k.tcName != null;
            h.title.setText(contact ? k.name : (k.tcName != null ? k.tcName + "  ·  Truecaller" : k.number));
            h.title.setTextColor(contact || k.tcName == null ? Color.parseColor("#202124") : Color.parseColor("#0b57d0"));
            h.tc.setVisibility(contact ? View.GONE : View.VISIBLE);
            h.tc.setOnClickListener(x -> openTruecallerSearch(k.number));
            String when = DateUtils.getRelativeDateTimeString(MainActivity.this, k.date,
                    DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString();
            String dur = k.duration > 0 ? " · " + DateUtils.formatElapsedTime(k.duration) : "";
            h.sub.setText((hasName ? k.number + " · " : "") + when + dur);

            h.wa.setOnClickListener(x -> openWhatsApp(k.number));
            v.setOnClickListener(x -> startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + k.number))));
            return v;
        }
    }

    static class Holder { TextView icon, title, sub; Button wa, tc; }
}
