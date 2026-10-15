package com.sentinelpay.sentinelpay.controller;

import com.sentinelpay.sentinelpay.model.BankEvent;
import com.sentinelpay.sentinelpay.model.BankSession;
import com.sentinelpay.sentinelpay.repository.BankEventRepository;
import com.sentinelpay.sentinelpay.repository.BankSessionRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/** JSON API behind the dashboard page (src/main/resources/static/index.html). */
@RestController
@RequestMapping("/api")
public class DashboardController {

    private static final List<String> CATEGORY_ORDER =
            List.of("authentication", "device", "behavioural", "temporal", "transactional");

    private final BankSessionRepository sessionRepo;
    private final BankEventRepository eventRepo;

    public DashboardController(BankSessionRepository sessionRepo, BankEventRepository eventRepo) {
        this.sessionRepo = sessionRepo;
        this.eventRepo = eventRepo;
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        List<BankSession> all = sessionRepo.findAll();
        long high = 0, medium = 0, low = 0, unscored = 0, anomalous = 0, anomalousFlagged = 0;

        Map<String, long[]> categories = new LinkedHashMap<>();   // [high, medium]
        for (String c : CATEGORY_ORDER) categories.put(c, new long[2]);
        Map<String, long[]> scenarios = new HashMap<>();          // [sessions, flagged, high]

        for (BankSession s : all) {
            String level = s.getRiskLevel();
            if (level == null) {
                unscored++;
            } else if (level.equals("HIGH")) {
                high++;
            } else if (level.equals("MEDIUM")) {
                medium++;
            } else {
                low++;
            }
            boolean flagged = "HIGH".equals(level) || "MEDIUM".equals(level);
            if (s.isAnomalous()) {
                anomalous++;
                if (flagged) anomalousFlagged++;
            }
            if (flagged && s.getTopCategory() != null) {
                long[] c = categories.computeIfAbsent(s.getTopCategory(), k -> new long[2]);
                c["HIGH".equals(level) ? 0 : 1]++;
            }
            String sc = s.getScenario() == null ? "NORMAL" : s.getScenario();
            long[] row = scenarios.computeIfAbsent(sc, k -> new long[3]);
            row[0]++;
            if (flagged) row[1]++;
            if ("HIGH".equals(level)) row[2]++;
        }

        List<Map<String, Object>> catList = new ArrayList<>();
        categories.forEach((name, v) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("category", name);
            m.put("high", v[0]);
            m.put("medium", v[1]);
            catList.add(m);
        });

        List<String> scenarioNames = new ArrayList<>(scenarios.keySet());
        scenarioNames.sort((a, b) -> {
            if (a.equals("NORMAL")) return 1;
            if (b.equals("NORMAL")) return -1;
            return a.compareTo(b);
        });
        List<Map<String, Object>> scList = new ArrayList<>();
        for (String name : scenarioNames) {
            long[] v = scenarios.get(name);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("scenario", name);
            m.put("sessions", v[0]);
            m.put("flagged", v[1]);
            m.put("high", v[2]);
            scList.add(m);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", all.size());
        out.put("unscored", unscored);
        out.put("high", high);
        out.put("medium", medium);
        out.put("low", low);
        out.put("anomalous", anomalous);
        out.put("anomalousFlagged", anomalousFlagged);
        out.put("categories", catList);
        out.put("scenarios", scList);
        return out;
    }

    @GetMapping("/alerts")
    public List<Map<String, Object>> alerts(@RequestParam(defaultValue = "ALL") String level,
                                            @RequestParam(defaultValue = "100") int limit) {
        String want = level.toUpperCase();
        return sessionRepo.findAll().stream()
                .filter(s -> s.getRiskLevel() != null && !"LOW".equals(s.getRiskLevel()))
                .filter(s -> want.equals("ALL") || want.equals(s.getRiskLevel()))
                .sorted(Comparator.comparingDouble(BankSession::getRiskScore).reversed())
                .limit(Math.max(1, Math.min(limit, 500)))
                .map(this::toMap)
                .toList();
    }

    @GetMapping("/sessions/{id}")
    public ResponseEntity<Map<String, Object>> session(@PathVariable Long id) {
        Optional<BankSession> found = sessionRepo.findById(id);
        if (found.isEmpty()) return ResponseEntity.notFound().build();
        BankSession s = found.get();
        Map<String, Object> m = toMap(s);
        List<Map<String, Object>> events = new ArrayList<>();
        for (BankEvent e : eventRepo.findByUserIdAndEventTimeBetweenOrderByEventTimeAsc(
                s.getUserId(), s.getStartTime(), s.getEndTime())) {
            Map<String, Object> ev = new LinkedHashMap<>();
            ev.put("time", e.getEventTime().toString());
            ev.put("type", e.getEventType());
            ev.put("device", e.getDeviceId());
            ev.put("region", e.getRegion());
            ev.put("amount", e.getAmount());
            ev.put("beneficiary", e.getBeneficiaryId());
            events.add(ev);
        }
        m.put("events", events);
        return ResponseEntity.ok(m);
    }

    private Map<String, Object> toMap(BankSession s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("userId", s.getUserId());
        m.put("startTime", s.getStartTime().toString());
        m.put("endTime", s.getEndTime().toString());
        m.put("riskScore", round(s.getRiskScore(), 4));
        m.put("riskLevel", s.getRiskLevel());
        m.put("topCategory", s.getTopCategory());
        m.put("scenario", s.getScenario());
        m.put("anomalous", s.isAnomalous());
        m.put("eventCount", s.getEventCount());
        m.put("failedAttempts", s.getFailedAttempts());
        m.put("newDevice", s.isNewDevice());
        m.put("newRegion", s.isNewRegion());
        m.put("beneficiaryAdded", s.isBeneficiaryAdded());
        m.put("transferCount", s.getTransferCount());
        m.put("maxTransferRatio", round(s.getMaxTransferRatio(), 2));
        m.put("loginHourDeviation", s.getLoginHourDeviation());
        m.put("hoursSincePrevSession", round(s.getHoursSincePrevSession(), 1));
        return m;
    }

    private static double round(double v, int digits) {
        double p = Math.pow(10, digits);
        return Math.round(v * p) / p;
    }
}
