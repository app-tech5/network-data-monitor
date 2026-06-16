package com.datamonitor.app;

import android.app.Activity;
import android.app.AppOpsManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private NetworkStatsManager statsManager;
    private PackageManager packageManager;
    private ArrayAdapter<String> adapter;
    private TextView permissionHint;
    private Button grantButton;
    private boolean polling;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (!polling) return;
            if (hasUsagePermission()) {
                permissionHint.setVisibility(View.GONE);
                grantButton.setVisibility(View.GONE);
                adapter.clear();
                adapter.addAll(loadUsage());
            } else {
                permissionHint.setVisibility(View.VISIBLE);
                grantButton.setVisibility(View.VISIBLE);
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        statsManager = (NetworkStatsManager) getSystemService(Context.NETWORK_STATS_SERVICE);
        packageManager = getPackageManager();
        permissionHint = findViewById(R.id.permissionHint);
        grantButton = findViewById(R.id.grantButton);
        ListView list = findViewById(R.id.list);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
        list.setAdapter(adapter);
        grantButton.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        polling = true;
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        polling = false;
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    private boolean hasUsagePermission() {
        AppOpsManager ops = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
        int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    private List<String> loadUsage() {
        Map<Integer, long[]> byUid = new HashMap<>();
        long end = System.currentTimeMillis();
        collect(byUid, ConnectivityManager.TYPE_WIFI, null, 0, end);
        collect(byUid, ConnectivityManager.TYPE_MOBILE, getSubscriberId(), 0, end);

        List<Integer> uids = new ArrayList<>();
        for (Map.Entry<Integer, long[]> e : byUid.entrySet()) {
            long[] b = e.getValue();
            if (b[0] + b[1] > 0) uids.add(e.getKey());
        }
        Collections.sort(uids, (a, b) -> {
            long[] ba = byUid.get(a), bb = byUid.get(b);
            return Long.compare(bb[0] + bb[1], ba[0] + ba[1]);
        });

        List<String> out = new ArrayList<>();
        for (int uid : uids) {
            long[] bytes = byUid.get(uid);
            out.add(labelFor(uid) + "\n↓ " + fmt(bytes[0]) + "  ↑ " + fmt(bytes[1]) + "  Σ " + fmt(bytes[0] + bytes[1]));
        }
        if (out.isEmpty()) out.add(getString(R.string.empty));
        return out;
    }

    private void collect(Map<Integer, long[]> map, int type, String subId, long start, long end) {
        try (NetworkStats stats = statsManager.querySummary(type, subId, start, end)) {
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket);
                int uid = bucket.getUid();
                long[] v = map.get(uid);
                if (v == null) {
                    v = new long[2];
                    map.put(uid, v);
                }
                v[0] += bucket.getRxBytes();
                v[1] += bucket.getTxBytes();
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private String getSubscriberId() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return null;
        TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        return tm != null ? tm.getSubscriberId() : null;
    }

    private String labelFor(int uid) {
        String[] names = packageManager.getPackagesForUid(uid);
        if (names != null && names.length > 0) {
            try {
                ApplicationInfo info = packageManager.getApplicationInfo(names[0], 0);
                return packageManager.getApplicationLabel(info).toString();
            } catch (PackageManager.NameNotFoundException ignored) {
            }
            return names[0];
        }
        return "Système (uid " + uid + ")";
    }

    private static String fmt(long bytes) {
        if (bytes < 1024) return bytes + " o";
        if (bytes < 1024 * 1024) return String.format(Locale.getDefault(), "%.1f Ko", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.getDefault(), "%.2f Mo", bytes / (1024.0 * 1024));
        return String.format(Locale.getDefault(), "%.2f Go", bytes / (1024.0 * 1024 * 1024));
    }
}
