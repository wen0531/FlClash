package com.follow.clash.service.tailnet;

import static org.junit.Assert.*;
import org.junit.Test;

public class ProbePolicyTest {
    @Test public void fourthAttemptGoesDirect() {
        ProbePolicy a = new ProbePolicy();
        for (int i = 0; i < 3; i++) {
            a.record("relay", "hkg", 273000, 1000L * i);
            assertEquals("中继 hkg 273 ms", a.detail);
            assertEquals(1000L * (i + 1), a.deadline);
        }
        a.record("direct", "", 10000, 3000);
        assertEquals("直连 10 ms", a.detail);
        assertFalse(a.due(32999));
        assertTrue(a.due(33000));
    }

    @Test public void independentBackoffAndRecovery() {
        ProbePolicy a = new ProbePolicy(), b = new ProbePolicy();
        a.record("direct", "", 8000, 0);
        for (int i = 1; i <= 5; i++) b.record("peer", "", 15000, 1000L * i);
        assertEquals(35000, b.deadline);
        assertEquals(30000, a.deadline);
        assertEquals(ProbePolicy.RELAY, b.kind);
        b.record("error", "", 0, 35000);
        assertEquals(95000, b.deadline);
        b.record("direct", "", 10000, 95000);
        b.record("error", "", 0, 125000);
        assertEquals(126000, b.deadline);
    }

    @Test public void aggregatesOnlyMeasuredPeers() {
        assertEquals(ProbePolicy.OFF, ProbePolicy.state(0, 0, 0));
        assertEquals(ProbePolicy.MIXED, ProbePolicy.state(1, 1, 0));
        assertEquals(ProbePolicy.MIXED, ProbePolicy.state(1, 0, 1));
        assertEquals(ProbePolicy.DIRECT, ProbePolicy.state(2, 0, 0));
        assertEquals(ProbePolicy.RELAY, ProbePolicy.state(0, 1, 0));
        assertEquals(ProbePolicy.ERROR, ProbePolicy.state(0, 0, 1));
    }
}
