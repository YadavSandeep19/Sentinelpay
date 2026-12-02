package com.sentinelpay.sentinelpay.controller;

import com.sentinelpay.sentinelpay.model.AppUser;
import com.sentinelpay.sentinelpay.model.BankEvent;
import com.sentinelpay.sentinelpay.repository.AppUserRepository;
import com.sentinelpay.sentinelpay.service.BankEventConsumer;
import com.sentinelpay.sentinelpay.service.SessionizationService;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Backend of the SentinelPay mini-bank (pages in static/bank/).
 * Every customer action is published to the same Kafka topic as the generator,
 * in the same event format, with scenario = LIVE. The bank itself does not
 * score anything; detection happens downstream in the pipeline.
 */
@RestController
@RequestMapping("/bank/api")
public class BankController {

    // demo credential, shown on the login page
    static final String DEMO_PASSWORD = "demo123";

    private static final String S_USER = "uid";
    private static final String S_DEVICE = "device";
    private static final String S_REGION = "region";
    private static final String S_OFFSET = "offsetSec";
    private static final String S_VIEWED = "viewed";

    private final AppUserRepository userRepo;
    private final KafkaTemplate<String, String> kafka;

    public BankController(AppUserRepository userRepo, KafkaTemplate<String, String> kafka) {
        this.userRepo = userRepo;
        this.kafka = kafka;
    }

    public record LoginRequest(Long customerId, String password, String device, String region, boolean usualHour) {}
    public record BeneficiaryRequest(String name) {}
    public record TransferRequest(String beneficiaryId, double amount) {}

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest req, HttpSession http) {
        if (req.customerId() == null) return error(HttpStatus.BAD_REQUEST, "Enter a customer ID.");
        Optional<AppUser> found = userRepo.findById(req.customerId());
        if (found.isEmpty()) return error(HttpStatus.NOT_FOUND, "No customer with this ID. Run /generate first.");
        AppUser u = found.get();

        String device = resolveDevice(u, req.device());
        String region = (req.region() == null || req.region().isBlank()) ? u.getHomeRegion() : req.region();
        long offset = req.usualHour() ? offsetToUsualHour(u) : 0;

        if (!DEMO_PASSWORD.equals(req.password())) {
            publish(u, now(offset), "LOGIN_FAILED", device, region, 0, null);
            return error(HttpStatus.UNAUTHORIZED, "Wrong password.");
        }

        http.setAttribute(S_USER, u.getId());
        http.setAttribute(S_DEVICE, device);
        http.setAttribute(S_REGION, region);
        http.setAttribute(S_OFFSET, offset);
        http.setAttribute(S_VIEWED, false);
        publish(u, now(offset), "LOGIN_SUCCESS", device, region, 0, null);
        return ResponseEntity.ok(Map.of("customerId", u.getId(), "device", device, "region", region));
    }

    @GetMapping("/account")
    public ResponseEntity<Map<String, Object>> account(HttpSession http) {
        AppUser u = current(http);
        if (u == null) return error(HttpStatus.UNAUTHORIZED, "Not logged in.");

        // one VIEW_BALANCE per login, so page refreshes do not inflate the action count
        if (!Boolean.TRUE.equals(http.getAttribute(S_VIEWED))) {
            publish(u, now(http), "VIEW_BALANCE", dev(http), reg(http), 0, null);
            http.setAttribute(S_VIEWED, true);
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("customerId", u.getId());
        m.put("balance", round2(u.getAccountBalance()));
        m.put("beneficiaries", beneficiaries(u));
        m.put("device", dev(http));
        m.put("region", reg(http));
        // demo panel only, a real bank would not show this
        Map<String, Object> demo = new LinkedHashMap<>();
        demo.put("homeRegion", u.getHomeRegion());
        demo.put("usualLoginHour", u.getUsualLoginHour());
        demo.put("usualTransferAmount", round2(u.getAvgTransferAmount()));
        demo.put("knownDevices", u.getKnownDevices());
        m.put("demo", demo);
        return ResponseEntity.ok(m);
    }

    @PostMapping("/beneficiary")
    public ResponseEntity<Map<String, Object>> addBeneficiary(@RequestBody BeneficiaryRequest req, HttpSession http) {
        AppUser u = current(http);
        if (u == null) return error(HttpStatus.UNAUTHORIZED, "Not logged in.");
        String name = req.name() == null ? "" : req.name().trim();
        if (name.isEmpty() || name.length() > 40) return error(HttpStatus.BAD_REQUEST, "Enter a name (max 40 characters).");

        String slug = name.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        String benId = "ben-" + u.getId() + "-" + slug;
        if (beneficiaries(u).contains(benId)) return error(HttpStatus.CONFLICT, "Beneficiary already exists.");

        u.setRegularBeneficiaries(u.getRegularBeneficiaries() + "," + benId);
        userRepo.save(u);
        publish(u, now(http), "ADD_BENEFICIARY", dev(http), reg(http), 0, benId);
        return ResponseEntity.ok(Map.of("beneficiaryId", benId));
    }

    @PostMapping("/transfer")
    public ResponseEntity<Map<String, Object>> transfer(@RequestBody TransferRequest req, HttpSession http) {
        AppUser u = current(http);
        if (u == null) return error(HttpStatus.UNAUTHORIZED, "Not logged in.");
        if (req.beneficiaryId() == null || !beneficiaries(u).contains(req.beneficiaryId()))
            return error(HttpStatus.BAD_REQUEST, "Choose one of your beneficiaries.");
        if (req.amount() <= 0) return error(HttpStatus.BAD_REQUEST, "Amount must be more than zero.");
        if (req.amount() > u.getAccountBalance()) return error(HttpStatus.BAD_REQUEST, "Insufficient balance.");

        u.setAccountBalance(u.getAccountBalance() - req.amount());
        userRepo.save(u);
        publish(u, now(http), "TRANSFER", dev(http), reg(http), req.amount(), req.beneficiaryId());
        return ResponseEntity.ok(Map.of("balance", round2(u.getAccountBalance())));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpSession http) {
        AppUser u = current(http);
        if (u != null) publish(u, now(http), "LOGOUT", dev(http), reg(http), 0, null);
        http.invalidate();
        return ResponseEntity.ok(Map.of("ok", true));
    }

    // ---------- helpers ----------

    private void publish(AppUser u, LocalDateTime t, String type, String device, String region,
                         double amount, String beneficiary) {
        BankEvent e = new BankEvent();
        e.setUserId(u.getId());
        e.setEventTime(t);
        e.setEventType(type);
        e.setDeviceId(device);
        e.setRegion(region);
        e.setIpAddress("10." + (Math.abs(region.hashCode()) % 200) + ".0." + (u.getId() % 250));
        e.setAmount(amount);
        e.setBeneficiaryId(beneficiary);
        e.setScenario(SessionizationService.LIVE);
        e.setCampaignId(null);
        // keyed by user id, same as the generator, so one user's events stay in order
        kafka.send(BankEventConsumer.TOPIC, String.valueOf(u.getId()), BankEventConsumer.encode(e));
    }

    /** "known-1" and "known-2" pick the customer's registered devices; anything else is a new device id. */
    private String resolveDevice(AppUser u, String requested) {
        String[] known = u.getKnownDevices().split(",");
        if (requested == null || requested.isBlank() || requested.equals("known-1")) return known[0];
        if (requested.equals("known-2") && known.length > 1) return known[1];
        String clean = requested.replaceAll("[^A-Za-z0-9-]", "");
        return clean.isEmpty() ? known[0] : clean;
    }

    /**
     * The demo usually runs at a different time of day than the customer's usual login hour.
     * With "usual hour" ticked, event times are shifted to today at that hour, so a normal
     * session is not flagged only because of when the demo happens.
     */
    private long offsetToUsualHour(AppUser u) {
        LocalDateTime nowT = LocalDateTime.now();
        LocalDateTime target = LocalDate.now().atTime(u.getUsualLoginHour(), nowT.getMinute(), nowT.getSecond());
        return Duration.between(nowT, target).getSeconds();
    }

    private LocalDateTime now(long offsetSec) {
        return LocalDateTime.now().plusSeconds(offsetSec);
    }

    private LocalDateTime now(HttpSession http) {
        Object o = http.getAttribute(S_OFFSET);
        return now(o == null ? 0 : (Long) o);
    }

    private AppUser current(HttpSession http) {
        Object id = http.getAttribute(S_USER);
        return id == null ? null : userRepo.findById((Long) id).orElse(null);
    }

    private String dev(HttpSession http) { return (String) http.getAttribute(S_DEVICE); }

    private String reg(HttpSession http) { return (String) http.getAttribute(S_REGION); }

    private static List<String> beneficiaries(AppUser u) {
        if (u.getRegularBeneficiaries() == null || u.getRegularBeneficiaries().isBlank()) return new ArrayList<>();
        return new ArrayList<>(Arrays.asList(u.getRegularBeneficiaries().split(",")));
    }

    private static double round2(double v) { return Math.round(v * 100) / 100.0; }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String msg) {
        return ResponseEntity.status(status).body(Map.of("error", msg));
    }
}
