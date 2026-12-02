package com.sentinelpay.sentinelpay.service;

import com.sentinelpay.sentinelpay.model.AppUser;
import com.sentinelpay.sentinelpay.model.BankEvent;
import com.sentinelpay.sentinelpay.model.BankSession;
import com.sentinelpay.sentinelpay.repository.AppUserRepository;
import com.sentinelpay.sentinelpay.repository.BankEventRepository;
import com.sentinelpay.sentinelpay.repository.BankSessionRepository;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class SessionizationService {

    private static final int TIMEOUT_MINUTES = 30;
    public static final String LIVE = "LIVE";

    private final BankEventRepository eventRepo;
    private final BankSessionRepository sessionRepo;
    private final AppUserRepository userRepo;

    public SessionizationService(BankEventRepository eventRepo, BankSessionRepository sessionRepo,
                                 AppUserRepository userRepo) {
        this.eventRepo = eventRepo;
        this.sessionRepo = sessionRepo;
        this.userRepo = userRepo;
    }

    public String run() {
        sessionRepo.deleteAllInBatch();
        Map<Long, AppUser> users = new HashMap<>();
        for (AppUser u : userRepo.findAll()) users.put(u.getId(), u);

        List<BankEvent> all = eventRepo.findAllByOrderByUserIdAscEventTimeAsc();
        List<BankSession> sessions = new ArrayList<>();

        List<BankEvent> current = new ArrayList<>();
        Long currentUser = null;
        LocalDateTime lastTime = null;
        LocalDateTime prevSessionEnd = null;

        for (BankEvent e : all) {
            boolean newUser = currentUser == null || !currentUser.equals(e.getUserId());
            boolean timeout = lastTime != null
                    && Duration.between(lastTime, e.getEventTime()).toMinutes() > TIMEOUT_MINUTES;
            boolean afterLogout = !current.isEmpty()
                    && current.get(current.size() - 1).getEventType().equals("LOGOUT");

            if (!current.isEmpty() && (newUser || timeout || afterLogout)) {
                BankSession s = build(current, users.get(currentUser), newUser ? null : prevSessionEnd);
                sessions.add(s);
                prevSessionEnd = s.getEndTime();
                current = new ArrayList<>();
            }
            if (newUser) prevSessionEnd = null;
            currentUser = e.getUserId();
            current.add(e);
            lastTime = e.getEventTime();
        }
        if (!current.isEmpty()) {
            sessions.add(build(current, users.get(currentUser), prevSessionEnd));
        }

        sessionRepo.saveAll(sessions);
        long anom = sessions.stream().filter(BankSession::isAnomalous).count();
        return "sessions=" + sessions.size() + ", anomalous=" + anom;
    }

    /**
     * Turns the events of one session into a BankSession with its label and features.
     * Used by the batch run above and by LiveSessionService for mini-bank sessions.
     */
    public BankSession build(List<BankEvent> evs, AppUser u, LocalDateTime prevEnd) {
        BankSession s = new BankSession();
        BankEvent first = evs.get(0);
        BankEvent last = evs.get(evs.size() - 1);
        s.setUserId(first.getUserId());
        s.setStartTime(first.getEventTime());
        s.setEndTime(last.getEventTime());
        s.setEventCount(evs.size());
        s.setActionCount(evs.size());

        // label: anomalous if any event came from an attack scenario.
        // LIVE events come from the mini-bank and have no ground truth, so they are never labelled anomalous.
        String scenario = "NORMAL";
        String campaign = null;
        boolean anomalous = false;
        boolean live = false;
        for (BankEvent e : evs) {
            if (LIVE.equals(e.getScenario())) {
                live = true;
                continue;
            }
            if (!e.getScenario().startsWith("NORMAL")) {
                anomalous = true;
                scenario = e.getScenario();
                campaign = e.getCampaignId();
                break;
            }
        }
        s.setAnomalous(anomalous);
        s.setScenario(anomalous ? scenario : (live ? LIVE : "NORMAL"));
        s.setCampaignId(campaign);

        Set<String> knownDevices = new HashSet<>(Arrays.asList(u.getKnownDevices().split(",")));
        int failed = 0, transfers = 0;
        boolean newDevice = false, newRegion = false, benAdded = false;
        double maxRatio = 0;
        for (BankEvent e : evs) {
            switch (e.getEventType()) {
                case "LOGIN_FAILED" -> failed++;
                case "ADD_BENEFICIARY" -> benAdded = true;
                case "TRANSFER" -> {
                    transfers++;
                    maxRatio = Math.max(maxRatio, e.getAmount() / u.getAvgTransferAmount());
                }
                default -> { }
            }
            if (!knownDevices.contains(e.getDeviceId())) newDevice = true;
            if (!e.getRegion().equals(u.getHomeRegion())) newRegion = true;
        }
        s.setFailedAttempts(failed);
        s.setNewDevice(newDevice);
        s.setNewRegion(newRegion);
        s.setBeneficiaryAdded(benAdded);
        s.setTransferCount(transfers);
        s.setMaxTransferRatio(maxRatio);

        int hour = first.getEventTime().getHour();
        int diff = Math.abs(hour - u.getUsualLoginHour());
        s.setLoginHourDeviation(Math.min(diff, 24 - diff));
        s.setHoursSincePrevSession(prevEnd == null ? 999
                : Duration.between(prevEnd, first.getEventTime()).toMinutes() / 60.0);
        return s;
    }
}