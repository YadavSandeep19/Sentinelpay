package com.sentinelpay.sentinelpay.controller;

import com.sentinelpay.sentinelpay.model.BankSession;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Tests the plain-language reasons shown on the live monitor. */
class LiveControllerReasonsTest {

    private static List<String> categories(List<Map<String, String>> reasons) {
        return reasons.stream().map(r -> r.get("category")).toList();
    }

    @Test
    void quietSessionGetsTheNoneReason() {
        List<Map<String, String>> r = LiveController.reasons(new BankSession());

        assertEquals(1, r.size());
        assertEquals("none", r.get(0).get("category"));
    }

    @Test
    void riskySessionListsEachCategoryOnce() {
        BankSession s = new BankSession();
        s.setFailedAttempts(3);
        s.setNewDevice(true);
        s.setBeneficiaryAdded(true);
        s.setLoginHourDeviation(6);
        s.setMaxTransferRatio(8.0);

        List<String> cats = categories(LiveController.reasons(s));

        assertTrue(cats.containsAll(List.of("authentication", "device", "behavioural", "temporal", "transactional")));
        assertFalse(cats.contains("none"));
    }

    @Test
    void smallTransferAndSmallHourShiftAreNotReported() {
        BankSession s = new BankSession();
        s.setLoginHourDeviation(2);
        s.setMaxTransferRatio(1.5);
        s.setTransferCount(1);

        assertEquals(List.of("none"), categories(LiveController.reasons(s)));
    }
}
