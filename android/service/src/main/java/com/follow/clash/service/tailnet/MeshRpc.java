package com.follow.clash.service.tailnet;

import com.follow.clash.core.mobile.Mobile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

final class MeshRpc implements AutoCloseable {
    private final ArrayBlockingQueue<JSONObject> replies = new ArrayBlockingQueue<>(4);
    private long handle;
    private int id;

    private JSONObject call(String method, JSONObject params, int timeout) throws Exception {
        if (Thread.interrupted()) throw new InterruptedException();
        JSONObject request = new JSONObject().put("jsonrpc", "2.0").put("id", ++id)
                .put("method", method).put("params", params);
        if (!Mobile.sendFrame(handle, request.toString().getBytes(StandardCharsets.UTF_8)))
            throw new IOException("send");
        JSONObject frame = replies.poll(timeout, TimeUnit.MILLISECONDS);
        if (frame == null || frame.optInt("id") != id || frame.has("error"))
            throw new IOException(method);
        return frame.getJSONObject("result");
    }

    JSONObject status() throws Exception {
        handle = Mobile.openSession(bytes -> {
            try {
                JSONObject frame = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                if (frame.has("id")) return replies.offer(frame);
            } catch (Exception ignored) { return false; }
            return true;
        });
        if (handle == 0) throw new IOException("session");
        call("core.hello", new JSONObject()
            .put("protocol", new JSONObject().put("min", 1).put("max", 1))
            .put("client", new JSONObject().put("name", "flclash-presence").put("version", "1")), 3000);
        return call("mesh.status", new JSONObject().put("network", "tailscale"), 4000);
    }

    JSONObject ping(String address) throws Exception {
        return call("mesh.ping", new JSONObject().put("network", "tailscale")
                .put("addr", address).put("timeoutMs", 5000), 6200);
    }

    @Override public void close() {
        if (handle != 0) Mobile.closeSession(handle);
        handle = 0;
    }
}
