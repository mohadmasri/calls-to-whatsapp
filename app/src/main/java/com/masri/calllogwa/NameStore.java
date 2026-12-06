package com.masri.calllogwa;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/** On-device store of names picked up from Truecaller notifications. */
public class NameStore {
    private static final int MAX_RECENT = 200;
    private static final int MAX_LOG = 40;
    private final SharedPreferences p;

    public NameStore(Context c) { p = c.getSharedPreferences("truecaller_names", Context.MODE_PRIVATE); }

    /** Last 9 digits: matches 0791234567, +962791234567 and 00962791234567 alike. */
    public static String key(String number) {
        String d = number == null ? "" : number.replaceAll("[^0-9]", "");
        return d.length() > 9 ? d.substring(d.length() - 9) : d;
    }

    public void putForNumber(String number, String name) {
        String k = key(number);
        if (k.length() < 6) return;
        p.edit().putString("n_" + k, name).apply();
    }

    public String forNumber(String number) { return p.getString("n_" + key(number), null); }

    /** A name seen without a number: matched later to a call by time. */
    public synchronized void putRecent(long time, String name) {
        JSONArray a = arr("recent");
        try {
            a.put(new JSONObject().put("t", time).put("name", name));
        } catch (Exception ignored) { }
        p.edit().putString("recent", trim(a, MAX_RECENT).toString()).apply();
    }

    /** Name from a notification posted between ring start - 30 s and call end + 3 min. */
    public String forCallTime(long callStart, long durationSec) {
        JSONArray a = arr("recent");
        long from = callStart - 30_000, to = callStart + durationSec * 1000 + 180_000;
        String best = null; long bestGap = Long.MAX_VALUE;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            long t = o.optLong("t");
            if (t < from || t > to) continue;
            long gap = Math.abs(t - callStart);
            if (gap < bestGap) { bestGap = gap; best = o.optString("name", null); }
        }
        return best;
    }

    public synchronized void log(String line) {
        JSONArray a = arr("log");
        a.put(line);
        p.edit().putString("log", trim(a, MAX_LOG).toString()).apply();
    }

    public String readLog() {
        JSONArray a = arr("log");
        StringBuilder sb = new StringBuilder();
        for (int i = a.length() - 1; i >= 0; i--) sb.append(a.optString(i)).append("\n\n");
        return sb.length() == 0 ? "Nothing captured yet. Wait for a call from an unknown number." : sb.toString();
    }

    private JSONArray arr(String k) {
        try { return new JSONArray(p.getString(k, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static JSONArray trim(JSONArray a, int max) {
        if (a.length() <= max) return a;
        JSONArray b = new JSONArray();
        for (int i = a.length() - max; i < a.length(); i++) b.put(a.opt(i));
        return b;
    }
}
