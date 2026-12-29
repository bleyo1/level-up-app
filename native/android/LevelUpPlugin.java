package app.levelup.planner;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

@CapacitorPlugin(name = "LevelUp")
public class LevelUpPlugin extends Plugin {
    static final String PREFS = "levelup_native";
    static final int WORKOUT_ID = 7002;
    static volatile String pendingBlock = null;

    @Override
    public void load() {
        Intent i = getActivity().getIntent();
        if (i != null && i.hasExtra("block_json")) pendingBlock = i.getStringExtra("block_json");
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        if (intent != null && intent.hasExtra("block_json")) {
            pendingBlock = intent.getStringExtra("block_json");
            try {
                notifyListeners("limitHit", new JSObject(pendingBlock), true);
            } catch (Exception ignored) {
            }
        }
    }

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences(PREFS, 0);
    }

    private void startActivityNew(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(i);
    }

    @PluginMethod
    public void getStatus(PluginCall call) {
        Context c = getContext();
        AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
        int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
        JSObject r = new JSObject();
        r.put("usage", mode == AppOpsManager.MODE_ALLOWED);
        r.put("overlay", Settings.canDrawOverlays(c));
        r.put("notif", ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).areNotificationsEnabled());
        call.resolve(r);
    }

    @PluginMethod
    public void openSettings(PluginCall call) {
        String type = call.getString("type", "");
        String pkg = getContext().getPackageName();
        Intent i;
        if ("usage".equals(type)) {
            i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        } else if ("overlay".equals(type)) {
            i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + pkg));
        } else if ("battery".equals(type)) {
            i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        } else {
            i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, pkg);
        }
        try {
            startActivityNew(i);
            call.resolve();
        } catch (Exception e) {
            call.reject("Nie można otworzyć ustawień");
        }
    }

    @PluginMethod
    public void getApps(PluginCall call) {
        PackageManager pm = getContext().getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN);
        q.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
        final List<String[]> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : list) {
            String p = ri.activityInfo.packageName;
            if (p.equals(getContext().getPackageName()) || !seen.add(p)) continue;
            apps.add(new String[]{p, String.valueOf(ri.loadLabel(pm))});
        }
        Collections.sort(apps, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                return a[1].compareToIgnoreCase(b[1]);
            }
        });
        JSArray arr = new JSArray();
        for (String[] a : apps) {
            JSObject o = new JSObject();
            o.put("pkg", a[0]);
            o.put("label", a[1]);
            arr.put(o);
        }
        JSObject r = new JSObject();
        r.put("apps", arr);
        call.resolve(r);
    }

    @PluginMethod
    public void setLimits(PluginCall call) {
        JSArray limits = call.getArray("limits");
        boolean enabled = Boolean.TRUE.equals(call.getBoolean("enabled", false));
        String json = limits == null ? "[]" : limits.toString();
        boolean any = limits != null && limits.length() > 0;
        prefs().edit().putString("limits", json).putBoolean("enabled", enabled && any).apply();
        Context c = getContext();
        Intent s = new Intent(c, LimitService.class);
        if (enabled && any) {
            try {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s);
                else c.startService(s);
            } catch (Exception e) {
                call.reject("Nie można uruchomić pilnowania limitów");
                return;
            }
        } else {
            c.stopService(s);
        }
        call.resolve();
    }

    @PluginMethod
    public void getUsage(PluginCall call) {
        JSObject r = new JSObject();
        try {
            UsageStatsManager usm = (UsageStatsManager) getContext().getSystemService(Context.USAGE_STATS_SERVICE);
            LimitService.Tracker t = new LimitService.Tracker();
            long now = System.currentTimeMillis();
            t.update(usm, now);
            JSONArray limits = new JSONArray(prefs().getString("limits", "[]"));
            SharedPreferences p = prefs();
            JSObject usage = new JSObject();
            for (int i = 0; i < limits.length(); i++) {
                String pkg = limits.getJSONObject(i).getString("pkg");
                usage.put(pkg, t.total(pkg, now) / 1000L);
            }
            r.put("usage", usage);
        } catch (Exception ignored) {
        }
        call.resolve(r);
    }

    @PluginMethod
    public void grantExtension(PluginCall call) {
        String pkg = call.getString("pkg", "");
        int seconds = call.getInt("seconds", 300);
        SharedPreferences p = prefs();
        String today = LimitService.dayKey(System.currentTimeMillis());
        SharedPreferences.Editor ed = p.edit();
        if (!today.equals(p.getString("ext_day", ""))) {
            for (Map.Entry<String, ?> en : p.getAll().entrySet()) {
                if (en.getKey().startsWith("ext_")) ed.remove(en.getKey());
            }
            ed.putString("ext_day", today);
        }
        long cur = today.equals(p.getString("ext_day", "")) ? p.getLong("ext_" + pkg, 0L) : 0L;
        ed.putLong("ext_" + pkg, cur + seconds * 1000L);
        ed.apply();
        pendingBlock = null;
        call.resolve();
    }

    @PluginMethod
    public void openApp(PluginCall call) {
        String target = call.getString("pkg", "");
        if (target == null || target.isEmpty()) {
            goHome(call);
            return;
        }
        Intent i = getContext().getPackageManager().getLaunchIntentForPackage(target);
        if (i == null) {
            call.reject("Nie znaleziono aplikacji");
            return;
        }
        startActivityNew(i);
        call.resolve();
    }

    @PluginMethod
    public void goHome(PluginCall call) {
        pendingBlock = null;
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_HOME);
        startActivityNew(i);
        call.resolve();
    }

    @PluginMethod
    public void takePending(PluginCall call) {
        JSObject r = new JSObject();
        try {
            if (pendingBlock != null) r = new JSObject(pendingBlock);
        } catch (Exception ignored) {
        }
        pendingBlock = null;
        call.resolve(r);
    }

    @PluginMethod
    public void workoutNotif(PluginCall call) {
        Context c = getContext();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("workout", "Trwający trening", NotificationManager.IMPORTANCE_LOW));
        }
        long elapsed = call.getData().optLong("elapsed", 0L);
        boolean running = Boolean.TRUE.equals(call.getBoolean("running", true));
        Intent li = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        PendingIntent pi = PendingIntent.getActivity(c, 2, li, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "workout") : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_stat_levelup)
                .setContentTitle(call.getString("title", "Trening"))
                .setContentText(call.getString("text", ""))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);
        if (running) {
            b.setShowWhen(true).setWhen(System.currentTimeMillis() - elapsed).setUsesChronometer(true);
        } else {
            long s = elapsed / 1000;
            b.setShowWhen(false).setSubText(call.getString("pausedLabel", "Wstrzymano") + " " + (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60));
        }
        nm.notify(WORKOUT_ID, b.build());
        call.resolve();
    }

    @PluginMethod
    public void workoutNotifStop(PluginCall call) {
        ((NotificationManager) getContext().getSystemService(Context.NOTIFICATION_SERVICE)).cancel(WORKOUT_ID);
        call.resolve();
    }

    @PluginMethod
    public void setBars(final PluginCall call) {
        final int color = Color.parseColor(call.getString("color", "#000000"));
        final boolean dark = !Boolean.TRUE.equals(call.getBoolean("light", false));
        getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Window w = getActivity().getWindow();
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                w.setStatusBarColor(color);
                w.setNavigationBarColor(color);
                View d = w.getDecorView();
                int f = d.getSystemUiVisibility();
                int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
                d.setSystemUiVisibility(dark ? (f & ~light) : (f | light));
                call.resolve();
            }
        });
    }
}
