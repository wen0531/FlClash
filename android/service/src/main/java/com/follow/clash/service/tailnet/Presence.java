package com.follow.clash.service.tailnet;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import com.follow.clash.service.R;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class Presence extends BroadcastReceiver {
    private static volatile Presence current;
    static final String KEY = "selected-v1";
    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("tailnet-presence", Context.MODE_PRIVATE);
    }

    private final Service service;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(1);
    private final ConnectivityManager cm;
    private final PendingIntent settings;
    private volatile int generation;
    private Future<?> job;
    private Notification base;
    private String label = "";
    private int icon;
    private boolean watching;
    private final ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) { changed(); }
        @Override public void onLost(Network network) { changed(); }
        private void changed() {
            ui.post(() -> {
                synchronized (Presence.class) {
                    if (awake() && current == Presence.this) restart();
                }
            });
        }
    };

    private Presence(Service s) {
        service = s;
        cm = s.getSystemService(ConnectivityManager.class);
        pool.setRemoveOnCancelPolicy(true);
        settings = PendingIntent.getActivity(s, 301, new Intent(s, TargetsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) s.registerReceiver(this, filter, Context.RECEIVER_NOT_EXPORTED);
        else s.registerReceiver(this, filter);
        try {
            cm.registerDefaultNetworkCallback(callback);
            watching = true;
        } catch (RuntimeException ignored) {}
    }

    public static synchronized Notification decorate(Service service, Notification original) {
        if (current == null || current.service != service) {
            if (current != null) stop(current.service);
            current = new Presence(service);
            current.restart();
        }
        current.base = original;
        return current.render();
    }

    public static synchronized void stop(Service s) {
        if (current == null || current.service != s) return;
        Presence p = current;
        current = null;
        p.generation++;
        p.pool.shutdownNow();
        if (p.job != null) p.job.cancel(true);
        p.ui.removeCallbacksAndMessages(null);
        s.unregisterReceiver(p);
        if (p.watching) p.cm.unregisterNetworkCallback(p.callback);
    }

    private Notification render() {
        try {
            Notification.Builder b = Notification.Builder.recoverBuilder(service, base.clone());
            b.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "直连设置", settings).build());
            if (icon != 0) b.setSmallIcon(icon);
            if (!label.isEmpty()) {
                CharSequence speed = base.extras.getCharSequence(Notification.EXTRA_TEXT, "");
                b.setContentText(label.replace('\n', ' ') + "  ·  " + speed);
                b.setStyle(new Notification.BigTextStyle().bigText(label + "\n" + speed));
            }
            return b.setOnlyAlertOnce(true).build();
        } catch (RuntimeException ex) {
            return base;
        }
    }

    private void refresh() {
        if (base == null) return;
        try {
            service.getSystemService(NotificationManager.class).notify(1, render());
        } catch (SecurityException ignored) {}
    }

    @Override public void onReceive(Context context, Intent intent) {
        synchronized (Presence.class) {
            if (current != this) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                cancel();
                label = "";
                icon = 0;
                refresh();
            } else if (job == null || Intent.ACTION_SCREEN_ON.equals(intent.getAction())) restart();
        }
    }

    private boolean awake() {
        return service.getSystemService(PowerManager.class).isInteractive();
    }

    static synchronized void reconfigure() {
        if (current != null) current.restart();
    }

    private void cancel() {
        generation++;
        if (job != null) job.cancel(true);
        job = null;
    }

    private void restart() {
        synchronized (Presence.class) {
            if (current != this) return;
            cancel();
            Set<String> ids = new HashSet<>(prefs(service).getStringSet(KEY, Collections.emptySet()));
            label = "";
            icon = 0;
            if (!ids.isEmpty() && awake()) {
                label = "Tailscale · 检测中";
                icon = R.drawable.ts_wait;
                int token = generation;
                job = pool.schedule(() -> cycle(token, ids, new HashMap<>()), 200, TimeUnit.MILLISECONDS);
            }
            refresh();
        }
    }

    private void cycle(int token, Set<String> ids, Map<String, ProbePolicy> schedules) {
        if (token != generation || !awake()) return;
        int direct = 0, relay = 0, failed = 0;
        long next = Long.MAX_VALUE;
        List<String> rows = new ArrayList<>();
        try (MeshRpc rpc = new MeshRpc()) {
            JSONObject state = rpc.status();
            if (!"running".equals(state.optString("state"))) {
                rows.add("Tailscale 未就绪");
            } else {
                JSONArray peers = state.getJSONArray("peers");
                for (int i = 0; i < peers.length(); i++) {
                    JSONObject peer = peers.getJSONObject(i);
                    if (!ids.contains(peer.getString("id"))) continue;
                    String name = peer.optString("name", "设备").replaceAll("[\\r\\n]", " ");
                    String id = peer.getString("id");
                    if (!peer.optBoolean("online")) {
                        rows.add(name + " · 离线");
                        schedules.remove(id);
                        continue;
                    }
                    if (token != generation || !awake()) return;
                    ProbePolicy plan = schedules.computeIfAbsent(id, k -> new ProbePolicy());
                    if (plan.due(SystemClock.elapsedRealtime())) {
                        try {
                            JSONObject pong = rpc.ping(peer.getJSONArray("addrs").getString(0));
                            plan.record(pong.getString("path"), pong.optString("via"),
                                    pong.getLong("latencyUs"), SystemClock.elapsedRealtime());
                        } catch (InterruptedException e) { return; }
                        catch (Exception e) { plan.record("error", "", 0, SystemClock.elapsedRealtime()); }
                    }
                    if (plan.kind == ProbePolicy.DIRECT) direct++;
                    else if (plan.kind == ProbePolicy.RELAY) relay++;
                    else failed++;
                    next = Math.min(next, plan.deadline);
                    rows.add(name + " · " + plan.detail);
                }
            }
        } catch (InterruptedException e) { return; }
        catch (Exception e) { failed++; rows.add("Tailscale · 状态读取失败"); }
        if (rows.isEmpty()) rows.add("请重新选择设备");
        int state = ProbePolicy.state(direct, relay, failed);
        long delay = Math.min(30000, Math.max(150, next - SystemClock.elapsedRealtime()));
        String summary = android.text.TextUtils.join("\n", rows);
        ui.post(() -> {
            synchronized (Presence.class) {
                if (token != generation || current != this || !awake()) return;
                label = summary;
                icon = new int[]{R.drawable.ts_wait, R.drawable.ts_direct, R.drawable.ts_relay,
                        R.drawable.ts_mixed, R.drawable.ts_failed}[state];
                refresh();
                job = pool.schedule(() -> cycle(token, ids, schedules), delay, TimeUnit.MILLISECONDS);
            }
        });
    }
}
