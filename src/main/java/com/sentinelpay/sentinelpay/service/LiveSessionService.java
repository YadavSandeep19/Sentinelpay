package com.sentinelpay.sentinelpay.service;

import com.sentinelpay.sentinelpay.model.AppUser;
import com.sentinelpay.sentinelpay.model.BankEvent;
import com.sentinelpay.sentinelpay.model.BankSession;
import com.sentinelpay.sentinelpay.repository.AppUserRepository;
import com.sentinelpay.sentinelpay.repository.BankEventRepository;
import com.sentinelpay.sentinelpay.repository.BankSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Closes and scores a mini-bank session as soon as its LOGOUT event has come through Kafka.
 * It reuses the same feature code (SessionizationService.build) and the same model as the batch pipeline.
 */
@Service
public class LiveSessionService {

    private static final Logger log = LoggerFactory.getLogger(LiveSessionService.class);
    private static final int LOOKBACK_HOURS = 6;

    private final BankEventRepository eventRepo;
    private final BankSessionRepository sessionRepo;
    private final AppUserRepository userRepo;
    private final SessionizationService sessionizer;
    private final SessionScoringService scorer;

    public LiveSessionService(BankEventRepository eventRepo, BankSessionRepository sessionRepo,
                              AppUserRepository userRepo, SessionizationService sessionizer,
                              SessionScoringService scorer) {
        this.eventRepo = eventRepo;
        this.sessionRepo = sessionRepo;
        this.userRepo = userRepo;
        this.sessionizer = sessionizer;
        this.scorer = scorer;
    }

    public void onLogout(BankEvent logout) {
        Optional<AppUser> user = userRepo.findById(logout.getUserId());
        if (user.isEmpty()) return;

        List<BankEvent> recent = eventRepo.findByUserIdAndScenarioAndEventTimeBetweenOrderByEventTimeAscIdAsc(
                logout.getUserId(), SessionizationService.LIVE,
                logout.getEventTime().minusHours(LOOKBACK_HOURS), logout.getEventTime());
        if (recent.isEmpty()) return;

        // the session is everything after the previous LOGOUT, up to and including this one
        int end = recent.size() - 1;
        int start = 0;
        for (int i = end - 1; i >= 0; i--) {
            if ("LOGOUT".equals(recent.get(i).getEventType())) {
                start = i + 1;
                break;
            }
        }
        List<BankEvent> evs = recent.subList(start, end + 1);

        LocalDateTime prevEnd = sessionRepo
                .findTopByUserIdAndScenarioOrderByEndTimeDesc(logout.getUserId(), SessionizationService.LIVE)
                .map(BankSession::getEndTime)
                .orElse(null);

        BankSession s = sessionizer.build(evs, user.get(), prevEnd);
        try {
            scorer.scoreOne(s);
        } catch (Exception ex) {
            log.warn("Scoring service not reachable, live session saved without a score: {}", ex.getMessage());
        }
        sessionRepo.save(s);
        log.info("Live session closed: user={} events={} risk={} score={}",
                s.getUserId(), s.getEventCount(), s.getRiskLevel(), s.getRiskScore());
    }
}
