package com.follow.clash.service.tailnet;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class TargetsActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Set<String> selected = new HashSet<>();
    private LinearLayout peers;
    private Button save;
    private TextView info;
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private TextView line(LinearLayout parent, String value, int size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setPadding(0, dp(8), 0, dp(8));
        parent.addView(text);
        return text;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        selected.addAll(Presence.prefs(this).getStringSet(Presence.KEY, Collections.emptySet()));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xff15191e);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(36), dp(24), dp(40));
        scroll.addView(box);
        setContentView(scroll);
        line(box, "FLCLASH    /    TAILSCALE", 13, 0xff80d9cb);
        line(box, "直连设置", 28, 0xfff4f7fa).setTypeface(Typeface.DEFAULT_BOLD);
        line(box, "勾选常用设备。亮屏时最多快速探测 5 次，直连后每 30 秒检查一次。熄屏停止额外探测。", 16, 0xffced5dd);
        line(box, "● 直连     ○ 中继     ◐ 混合     ! 异常", 15, 0xff80d9cb);
        info = line(box, "正在读取 Tailscale 设备…", 14, 0xffbdc8d6);
        peers = new LinearLayout(this);
        peers.setOrientation(LinearLayout.VERTICAL);
        box.addView(peers);
        save = new Button(this);
        save.setText("保存并立即检测");
        save.setEnabled(false);
        save.setOnClickListener(v -> applyTargets());
        box.addView(save);
        Button disable = new Button(this);
        disable.setText("关闭全部额外探测");
        disable.setOnClickListener(v -> { selected.clear(); applyTargets(); });
        box.addView(disable);
        line(box, "仅测试版 · 从 FlClash 常驻通知再次进入。离线设备会跳过，延迟为最近一次的检测结果。", 13, 0xffa5b3c4);
        worker.execute(() -> {
            try (MeshRpc rpc = new MeshRpc()) {
                JSONObject status = rpc.status();
                if (!"running".equals(status.optString("state"))) throw new IllegalStateException();
                JSONArray list = status.getJSONArray("peers");
                runOnUiThread(() -> showPeers(list));
            } catch (Exception e) {
                runOnUiThread(() -> info.setText("请先在测试版启用并登录 Tailscale，确认 VPN 正在运行后重新进入。"));
            }
        });
    }

    private void showPeers(JSONArray list) {
        if (isDestroyed() || isFinishing()) return;
        Set<String> known = new HashSet<>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject peer = list.optJSONObject(i);
            if (peer == null) continue;
            String id = peer.optString("id");
            JSONArray addresses = peer.optJSONArray("addrs");
            if (id.isEmpty() || addresses == null || addresses.length() == 0) continue;
            known.add(id);
            CheckBox row = new CheckBox(this);
            row.setText(peer.optString("name") + "  ·  " + (peer.optBoolean("online") ? "在线" : "离线")
                    + "\n" + addresses.optString(0));
            row.setTextColor(0xfff4f7fa);
            row.setTextSize(16);
            row.setButtonTintList(ColorStateList.valueOf(0xff80d9cb));
            row.setPadding(dp(12), dp(12), 0, dp(12));
            row.setChecked(selected.contains(id));
            row.setOnCheckedChangeListener((button, on) -> {
                if (on) selected.add(id); else selected.remove(id);
                save.setEnabled(!selected.isEmpty());
            });
            peers.addView(row);
        }
        selected.retainAll(known);
        info.setText(known.isEmpty() ? "没有可选设备，请检查组网登录状态。" : "目标设备  ·  " + known.size());
        save.setEnabled(!selected.isEmpty());
    }

    private void applyTargets() {
        Presence.prefs(this).edit().putStringSet(Presence.KEY, new HashSet<>(selected)).apply();
        Presence.reconfigure();
        finish();
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
