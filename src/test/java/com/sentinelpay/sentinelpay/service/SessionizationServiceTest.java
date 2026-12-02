package com.sentinelpay.sentinelpay.service;

import com.sentinelpay.sentinelpay.model.AppUser;
import com.sentinelpay.sentinelpay.model.BankEvent;
import com.sentinelpay.sentinelpay.model.BankSession;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for the session labels and the five feature categories. No database or Kafka needed. */
class SessionizationServiceTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 1, 10, 10, 0);

    private final SessionizationService service = new SessionizationService(null, null, null);

    private AppUser user(int usualHour) {
        AppUser u = new AppUser();
        u.setId(1L);
        u.setHomeRegion("Delhi");
        u.setUsualLoginHour(usualHour);
        u.setAvgTransferAmount(5000);
        u.setKnownDevices("dev-1-a,dev-1-b");
        u.setRegularBeneficiaries("ben-1-1,ben-1-2");
        return u;
    }

    private BankEvent ev(String type, LocalDateTime t, String device, String region, double amount, String scenario) {
        BankEvent e = new BankEvent();
        e.setUserId(1L);
        e.setEventTime(t);
        e.setEventType(type);
        e.setDeviceId(device);
        e.setRegion(region);
        e.setAmount(amount);
        e.setScenario(scenario);
        return e;
    }

    @Test
    void normalSessionHasNoFlagsAndIsLabelledNormal() {
        List<BankEvent> evs = List.of(
                ev("LOGIN_SUCCESS", T0, "dev-1-a", "Delhi", 0, "NORMAL"),
                ev("VIEW_BALANCE", T0.plusMinutes(1), "dev-1-a", "Delhi", 0, "NORMAL"),
                ev("LOGOUT", T0.plusMinutes(3), "dev-1-a", "Delhi", 0, "NORMAL"));
        BankSession s = service.build(evs, user(10), null);

        assertFalse(s.isAnomalous());
        assertEquals("NORMAL", s.getScenario());
        assertEquals(0, s.getFailedAttempts());
        assertFalse(s.isNewDevice());
        assertFalse(s.isNewRegion());
        assertFalse(s.isBeneficiaryAdded());
        assertEquals(0, s.getTransferCount());
        assertEquals(0, s.getLoginHourDeviation());
        assertEquals(3, s.getActionCount());
    }

    @Test
    void attackSessionGetsLabelCampaignAndAllFeatureCategories() {
        List<BankEvent> evs = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            evs.add(ev("LOGIN_FAILED", T0.plusSeconds(15L * i), "dev-attacker-9", "Mumbai", 0, "ACCOUNT_TAKEOVER"));
        }
        evs.add(ev("LOGIN_SUCCESS", T0.plusMinutes(1), "dev-attacker-9", "Mumbai", 0, "ACCOUNT_TAKEOVER"));
        evs.add(ev("ADD_BENEFICIARY", T0.plusMinutes(2), "dev-attacker-9", "Mumbai", 0, "ACCOUNT_TAKEOVER"));
        evs.add(ev("TRANSFER", T0.plusMinutes(3), "dev-attacker-9", "Mumbai", 40000, "ACCOUNT_TAKEOVER"));
        evs.forEach(e -> e.setCampaignId("camp-1-5"));
        BankSession s = service.build(evs, user(10), null);

        assertTrue(s.isAnomalous());
        assertEquals("ACCOUNT_TAKEOVER", s.getScenario());
        assertEquals("camp-1-5", s.getCampaignId());
        assertEquals(3, s.getFailedAttempts());
        assertTrue(s.isNewDevice());
        assertTrue(s.isNewRegion());
        assertTrue(s.isBeneficiaryAdded());
        assertEquals(1, s.getTransferCount());
        assertEquals(8.0, s.getMaxTransferRatio(), 1e-9);
    }

    @Test
    void liveSessionsAreNeverLabelledAnomalous() {
        List<BankEvent> evs = List.of(
                ev("LOGIN_SUCCESS", T0, "dev-attacker-1", "Dubai", 0, SessionizationService.LIVE),
                ev("TRANSFER", T0.plusMinutes(1), "dev-attacker-1", "Dubai", 90000, SessionizationService.LIVE),
                ev("LOGOUT", T0.plusMinutes(2), "dev-attacker-1", "Dubai", 0, SessionizationService.LIVE));
        BankSession s = service.build(evs, user(10), null);

        assertFalse(s.isAnomalous());
        assertEquals(SessionizationService.LIVE, s.getScenario());
        // the features still show the risky behaviour, only the ground-truth label is missing
        assertTrue(s.isNewDevice());
        assertTrue(s.isNewRegion());
        assertEquals(18.0, s.getMaxTransferRatio(), 1e-9);
    }

    @Test
    void hoursSincePreviousSessionIs999ForTheFirstSession() {
        List<BankEvent> evs = List.of(
                ev("LOGIN_SUCCESS", T0, "dev-1-a", "Delhi", 0, "NORMAL"),
                ev("LOGOUT", T0.plusMinutes(2), "dev-1-a", "Delhi", 0, "NORMAL"));

        assertEquals(999.0, service.build(evs, user(10), null).getHoursSincePrevSession(), 1e-9);
        // previous session ended 6 hours before this one started
        assertEquals(6.0, service.build(evs, user(10), T0.minusHours(6)).getHoursSincePrevSession(), 1e-9);
    }

    @Test
    void loginHourDeviationWrapsAroundMidnight() {
        // usual hour 23, login at 01:00 is two hours apart, not twenty-two
        LocalDateTime t = LocalDateTime.of(2026, 1, 11, 1, 0);
        List<BankEvent> evs = List.of(
                ev("LOGIN_SUCCESS", t, "dev-1-a", "Delhi", 0, "NORMAL"),
                ev("LOGOUT", t.plusMinutes(2), "dev-1-a", "Delhi", 0, "NORMAL"));

        assertEquals(2, service.build(evs, user(23), null).getLoginHourDeviation());
    }

    @Test
    void maxTransferRatioUsesTheLargestTransfer() {
        List<BankEvent> evs = List.of(
                ev("LOGIN_SUCCESS", T0, "dev-1-a", "Delhi", 0, "NORMAL"),
                ev("TRANSFER", T0.plusMinutes(1), "dev-1-a", "Delhi", 2500, "NORMAL"),
                ev("TRANSFER", T0.plusMinutes(2), "dev-1-a", "Delhi", 15000, "NORMAL"),
                ev("LOGOUT", T0.plusMinutes(3), "dev-1-a", "Delhi", 0, "NORMAL"));
        BankSession s = service.build(evs, user(10), null);

        assertEquals(2, s.getTransferCount());
        assertEquals(3.0, s.getMaxTransferRatio(), 1e-9);
    }
}
