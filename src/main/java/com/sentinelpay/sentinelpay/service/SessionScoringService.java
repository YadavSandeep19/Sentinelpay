package com.sentinelpay.sentinelpay.service;

import com.sentinelpay.sentinelpay.model.BankSession;
import com.sentinelpay.sentinelpay.repository.BankSessionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.*;

/**
 * Sends stored sessions to the Python scoring service and saves risk score,
 * risk level and top category back on each session.
 */
@Service
public class SessionScoringService {

    private static final int BATCH = 500;

    private final BankSessionRepository sessionRepo;
    private final RestClient client;

    public SessionScoringService(BankSessionRepository sessionRepo,
                                 @Value("${scoring.url:http://localhost:8000}") String scoringUrl) {
        this.sessionRepo = sessionRepo;
        this.client = RestClient.create(scoringUrl);
    }

    public String run() {
        List<BankSession> all = sessionRepo.findAll();
        Map<Long, BankSession> byId = new HashMap<>();
        for (BankSession s : all) byId.put(s.getId(), s);

        for (int i = 0; i < all.size(); i += BATCH) {
            List<BankSession> chunk = all.subList(i, Math.min(i + BATCH, all.size()));
            List<Map<String, Object>> payload = new ArrayList<>();
            for (BankSession s : chunk) payload.add(toPayload(s));

            List<Map<String, Object>> result = client.post()
                    .uri("/score")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
            if (result == null) continue;

            for (Map<String, Object> r : result) {
                BankSession s = byId.get(((Number) r.get("id")).longValue());
                s.setRiskScore(((Number) r.get("score")).doubleValue());
                s.setRiskLevel((String) r.get("risk"));
                s.setTopCategory((String) r.get("top_category"));
                s.setDetectorVotes(votes(r));
            }
        }
        sessionRepo.saveAll(all);

        long high = all.stream().filter(s -> "HIGH".equals(s.getRiskLevel())).count();
        long medium = all.stream().filter(s -> "MEDIUM".equals(s.getRiskLevel())).count();
        long low = all.stream().filter(s -> "LOW".equals(s.getRiskLevel())).count();
        long anomalousFlagged = all.stream()
                .filter(s -> s.isAnomalous() && !"LOW".equals(s.getRiskLevel())).count();
        long anomalous = all.stream().filter(BankSession::isAnomalous).count();
        return "scored=" + all.size() + ", HIGH=" + high + ", MEDIUM=" + medium + ", LOW=" + low
                + ", anomalous sessions flagged (MEDIUM or HIGH)=" + anomalousFlagged + " of " + anomalous
                + " (includes sessions of users the model trained on)";
    }

    /** Scores a single session (used for live mini-bank sessions). Does not save it. */
    public void scoreOne(BankSession s) {
        List<Map<String, Object>> result = client.post()
                .uri("/score")
                .contentType(MediaType.APPLICATION_JSON)
                .body(List.of(toPayload(s)))
                .retrieve()
                .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
        if (result == null || result.isEmpty()) return;
        Map<String, Object> r = result.get(0);
        s.setRiskScore(((Number) r.get("score")).doubleValue());
        s.setRiskLevel((String) r.get("risk"));
        s.setTopCategory((String) r.get("top_category"));
        s.setDetectorVotes(votes(r));
    }

    /** Detectors that alerted on the session, as sent by the scoring service ("votes" is a list of names). */
    private static String votes(Map<String, Object> r) {
        Object v = r.get("votes");
        if (!(v instanceof List<?> list)) return "";
        List<String> names = new ArrayList<>();
        for (Object o : list) names.add(String.valueOf(o));
        return String.join(",", names);
    }

    private Map<String, Object> toPayload(BankSession s) {
        Map<String, Object> m = new LinkedHashMap<>();
        // a live session is scored before it is saved, so it has no id yet; the scoring service needs a number
        m.put("id", s.getId() == null ? 0L : s.getId());
        m.put("failed_attempts", s.getFailedAttempts());
        m.put("new_device", s.isNewDevice() ? 1 : 0);
        m.put("new_region", s.isNewRegion() ? 1 : 0);
        m.put("beneficiary_added", s.isBeneficiaryAdded() ? 1 : 0);
        m.put("action_count", s.getActionCount());
        m.put("login_hour_deviation", s.getLoginHourDeviation());
        m.put("hours_since_prev_session", s.getHoursSincePrevSession());
        m.put("transfer_count", s.getTransferCount());
        m.put("max_transfer_ratio", s.getMaxTransferRatio());
        return m;
    }
}
