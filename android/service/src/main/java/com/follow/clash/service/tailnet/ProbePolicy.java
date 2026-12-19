package com.follow.clash.service.tailnet;

final class ProbePolicy {
    static final int OFF = 0, DIRECT = 1, RELAY = 2, MIXED = 3, ERROR = 4;
    private int misses;

    int kind;
    long deadline;
    String detail;

    boolean due(long now) {
        return now >= deadline;
    }

    void record(String path, String via, long us, long now) {
        String timing = " " + Math.round(us / 1000.0) + " ms";
        switch (path) {
            case "direct":
                kind = DIRECT;
                detail = "直连" + timing;
                misses = 0;
                deadline = now + 30000;
                return;
            case "relay":
                kind = RELAY;
                detail = "中继 " + via + timing;
                break;
            case "peer":
                kind = RELAY;
                detail = "节点中继" + timing;
                break;
            default:
                kind = ERROR;
                detail = "无响应";
        }
        misses = Math.min(8, misses + 1);
        deadline = now + (misses < 5 ? 1000 : 30000L << (misses - 5));
    }

    static int state(int direct, int relayed, int failed) {
        if (direct + relayed == 0) return failed > 0 ? ERROR : OFF;
        if (failed > 0 || (direct > 0 && relayed > 0)) return MIXED;
        return direct > 0 ? DIRECT : RELAY;
    }
}
