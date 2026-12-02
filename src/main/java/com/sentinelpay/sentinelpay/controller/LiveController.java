package com.sentinelpay.sentinelpay.controller;

import com.sentinelpay.sentinelpay.model.BankEvent;
import com.sentinelpay.sentinelpay.model.BankSession;
import com.sentinelpay.sentinelpay.repository.BankEventRepository;
import com.sentinelpay.sentinelpay.repository.BankSessionRepository;
import com.sentinelpay.sentinelpay.service.SessionizationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/** JSON API behind the live monitor page (static/monitor.html). */
@RestController
@RequestMapping("/api/live")
public class LiveController {

    private final BankEventRepository eventRepo;
    private final BankSessionRepository sessionRepo;

    public LiveController(BankEventRepository eventRepo, BankSessionRepository sessionRepo) {
        this.eventRepo = eventRepo;
        this.sessionRepo = sessionRepo;
    }

    /** Live events stored by the Kafka consumer. after=0 returns the latest 25. */
    @GetMapping("/events")
    public List<Map<String, Object>> events(@RequestParam(defaultValue = "0") long after) {
        List<BankEvent> evs;
        if (after <= 0) {
            evs = new ArrayList<>(eventRepo.findTop25ByScenarioOrderByIdDesc(SessionizationService.LIVE));
            Collections.reverse(evs);
        } else {
            evs = eventRepo.findTop50ByScenarioAndIdGreaterThanOrderByIdAsc(SessionizationService.LIVE, after);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (BankEvent e : evs) out.add(eventMap(e));
        return out;
    }

    /** Latest live sessions with score, level and readable reasons. */
    @GetMapping("/sessions")
    public List<Map<String, Object>> sessions() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BankSession s : sessionRepo.findTop20ByScenarioOrderByIdDesc(SessionizationService.LIVE)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("userId", s.getUserId());
            m.put("startTime", s.getStartTime().toString());
            m.put("endTime", s.getEndTime().toString());
            m.put("riskScore", Math.round(s.getRiskScore() * 10000) / 10000.0);
            m.put("riskLevel", s.getRiskLevel());
            m.put("topCategory", s.getTopCategory());
            m.put("detectorVotes", s.getDetectorVotes() == null || s.getDetectorVotes().isEmpty()
                    ? List.of() : Arrays.asList(s.getDetectorVotes().split(",")));
            m.put("eventCount", s.getEventCount());
            m.put("reasons", reasons(s));
            List<Map<String, Object>> evs = new ArrayList<>();
            for (BankEvent e : eventRepo.findByUserIdAndEventTimeBetweenOrderByEventTimeAsc(
                    s.getUserId(), s.getStartTime(), s.getEndTime())) {
                if (SessionizationService.LIVE.equals(e.getScenario())) evs.add(eventMap(e));
            }
            m.put("events", evs);
            out.add(m);
        }
        return out;
    }

    /** Plain-language evidence behind a score, grouped by the five categories. */
    static List<Map<String, String>> reasons(BankSession s) {
        List<Map<String, String>> r = new ArrayList<>();
        if (s.getFailedAttempts() > 0)
            r.add(reason("authentication", s.getFailedAttempts() + " failed login attempt(s) in the session"));
        if (s.isNewDevice())
            r.add(reason("device", "Device not seen before for this customer"));
        if (s.isNewRegion())
            r.add(reason("device", "Login from outside the customer's home region"));
        if (s.isBeneficiaryAdded())
            r.add(reason("behavioural", "New beneficiary added in this session"));
        if (s.getLoginHourDeviation() >= 4)
            r.add(reason("temporal", "Login " + s.getLoginHourDeviation() + " hours away from the usual time"));
        if (s.getTransferCount() >= 3)
            r.add(reason("transactional", s.getTransferCount() + " transfers in one session"));
        if (s.getMaxTransferRatio() >= 3)
            r.add(reason("transactional", String.format("Transfer %.1fx the customer's usual amount", s.getMaxTransferRatio())));
        if (r.isEmpty())
            r.add(reason("none", "Session matches the customer's usual pattern"));
        return r;
    }

    private static Map<String, String> reason(String category, String text) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("category", category);
        m.put("text", text);
        return m;
    }

    private static Map<String, Object> eventMap(BankEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("userId", e.getUserId());
        m.put("time", e.getEventTime().toString());
        m.put("type", e.getEventType());
        m.put("device", e.getDeviceId());
        m.put("region", e.getRegion());
        m.put("amount", e.getAmount());
        m.put("beneficiary", e.getBeneficiaryId());
        return m;
    }
}
