package app.levelup.planner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public class LimitService extends Service {
    static final int NID = 7003, ALERT_ID = 7004;
    private volatile boolean run = false;
    private Thread worker;

    /** Liczy czas na pierwszym planie od północy, na podstawie zdarzeń systemowych. */
    static class Tracker {
        String day = "";
        long lastEnd = 0;
        final Map<String, Long> used = new HashMap<>();
        final Map<String, Long> fgStart = new HashMap<>();

        void update(UsageStatsManager usm, long now) {
            String today = dayKey(now);
            if (!today.equals(day) || lastEnd == 0) {
                day = today;
                used.clear();
                fgStart.clear();
                lastEnd = startOfDay(now);
            }
            UsageEvents ev = usm.queryEvents(lastEnd, now);
            UsageEvents.Event e = new UsageEvents.Event();
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                String p = e.getPackageName();
                int t = e.getEventType();
                if (t == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    fgStart.put(p, e.getTimeStamp());
                } else if (t == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                    Long s = fgStart.remove(p);
                    if (s != null) {
                        Long u = used.get(p);
                        used.put(p, (u == null ? 0L : u) + Math.max(0L, e.getTimeStamp() - s));
                    }
                }
            }
            lastEnd = now;
        }

        long total(String pkg, long now) {
            Long u = used.get(pkg);
            Long s = fgStart.get(pkg);
            return (u == null ? 0L : u) + (s == null ? 0L : Math.max(0L, now - s));
        }

        String foreground() {
            String fg = null;
            long best = 0;
            for (Map.Entry<String, Long> en : fgStart.entrySet()) {
                if (en.getValue() >= best) {
                    best = en.getValue();
                    fg = en.getKey();
                }
            }
            return fg;
        }
    }

    static String dayKey(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        return c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1) + "-" + c.get(Calendar.DAY_OF_MONTH);
    }

    static long startOfDay(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static long extra(SharedPreferences p, String pkg, String today) {
        return today.equals(p.getString("ext_day", "")) ? p.getLong("ext_" + pkg, 0L) : 0L;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startFg();
        if (worker == null || !worker.isAlive()) {
            run = true;
            worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    loop();
                }
            }, "levelup-guard");
            worker.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        run = false;
        super.onDestroy();
    }

    private void startFg() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("guard", "Pilnowanie limitów", NotificationManager.IMPORTANCE_LOW));
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "guard") : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_levelup)
                .setContentTitle("Level Up pilnuje limitów")
                .setContentText("Limity czasu w aplikacjach są aktywne")
                .setOngoing(true);
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NID, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NID, b.build());
        }
    }

    private void loop() {
        UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        SharedPreferences prefs = getSharedPreferences(LevelUpPlugin.PREFS, 0);
        Tracker tr = new Tracker();
        long lastBlock = 0;
        while (run) {
            try {
                long now = System.currentTimeMillis();
                tr.update(usm, now);
                String fg = tr.foreground();
                if (fg != null && !fg.equals(getPackageName())) {
                    JSONArray limits = new JSONArray(prefs.getString("limits", "[]"));
                    for (int i = 0; i < limits.length(); i++) {
                        JSONObject o = limits.getJSONObject(i);
                        if (!fg.equals(o.getString("pkg"))) continue;
                        long total = tr.total(fg, now);
                        long allowed = o.getLong("sec") * 1000L + extra(prefs, fg, tr.day);
                        if (total >= allowed && now - lastBlock > 4000) {
                            lastBlock = now;
                            block(fg, o.optString("label", fg), total, allowed);
                        }
                    }
                }
            } catch (Exception ex) {
                // ignorujemy pojedyncze błędy odczytu, pętla działa dalej
            }
            try {
                Thread.sleep(2000);
            } catch (InterruptedException ie) {
                break;
            }
        }
    }

    private void block(String pkg, String label, long used, long allowed) throws Exception {
        JSONObject o = new JSONObject();
        o.put("pkg", pkg);
        o.put("label", label);
        o.put("usedMs", used);
        o.put("limitMs", allowed);
        LevelUpPlugin.pendingBlock = o.toString();
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtra("block_json", o.toString());
        try {
            startActivity(i);
        } catch (Exception ignored) {
        }
        // zapasowo: powiadomienie, gdyby system zablokował otwarcie z tła
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("alert", "Limity wyczerpane", NotificationManager.IMPORTANCE_HIGH));
        }
        PendingIntent pi = PendingIntent.getActivity(this, 1, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "alert") : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_levelup)
                .setContentTitle("Limit wyczerpany: " + label)
                .setContentText("Stuknij, aby wrócić do Level Up")
                .setContentIntent(pi)
                .setAutoCancel(true);
        nm.notify(ALERT_ID, b.build());
    }
}
