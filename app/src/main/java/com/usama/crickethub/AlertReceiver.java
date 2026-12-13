package com.usama.crickethub;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

/** Match reminders: set from the page, shown 15 minutes before the start, and put back after a restart. */
public class AlertReceiver extends BroadcastReceiver {
    private static final String ACTION = "com.usama.crickethub.ALERT";
    private static final String CHANNEL = "matches";

    static void save(Context c, String json) {
        SharedPreferences sp = c.getSharedPreferences("alerts", Context.MODE_PRIVATE);
        cancelAll(c, sp.getString("list", "[]"));
        sp.edit().putString("list", json == null ? "[]" : json).apply();
        scheduleAll(c, json);
    }

    private static PendingIntent pi(Context c, JSONObject a) {
        Intent i = new Intent(c, AlertReceiver.class).setAction(ACTION)
                .putExtra("id", a.optString("id"))
                .putExtra("title", a.optString("title"))
                .putExtra("text", a.optString("text"));
        return PendingIntent.getBroadcast(c, a.optString("id").hashCode(), i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void cancelAll(Context c, String json) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) am.cancel(pi(c, arr.getJSONObject(i)));
        } catch (Exception ignored) { }
    }

    private static void scheduleAll(Context c, String json) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        long now = System.currentTimeMillis();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject a = arr.getJSONObject(i);
                long at = a.optLong("at");
                if (at <= now) continue;
                if (Build.VERSION.SDK_INT >= 23) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c, a));
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, at, pi(c, a));
                }
            }
        } catch (Exception ignored) { }
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            scheduleAll(c, c.getSharedPreferences("alerts", Context.MODE_PRIVATE).getString("list", "[]"));
            return;
        }
        if (!ACTION.equals(intent.getAction())) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Match reminders",
                    NotificationManager.IMPORTANCE_HIGH));
            b = new Notification.Builder(c, CHANNEL);
        } else {
            b = new Notification.Builder(c);
        }
        String id = intent.getStringExtra("id");
        Intent open = new Intent(c, MainActivity.class).putExtra("match", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, id == null ? 0 : id.hashCode(), open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String text = intent.getStringExtra("text");
        b.setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(intent.getStringExtra("title"))
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(tap)
                .setAutoCancel(true);
        nm.notify(id == null ? 1 : id.hashCode(), b.build());
    }
}
