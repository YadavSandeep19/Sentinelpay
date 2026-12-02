package com.sentinelpay.sentinelpay.service;

import com.sentinelpay.sentinelpay.model.AppUser;
import com.sentinelpay.sentinelpay.model.BankEvent;
import com.sentinelpay.sentinelpay.repository.AppUserRepository;
import com.sentinelpay.sentinelpay.repository.BankEventRepository;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Synthetic e-banking event generator.
 *
 * overlap (0 to 1) controls how much normal behaviour looks like an attack, and how much
 * an attack looks like normal behaviour:
 *   - normal customers more often use a new phone, travel, mistype their password several
 *     times, add a beneficiary and make a large payment, or log in at an odd hour;
 *   - attacks more often use a "stealthy" variant (fewer failed logins, smaller transfers).
 * attackRate is the chance per user per day that an attack (or attack campaign) is injected.
 * spread = 0 gives the usual mix of single-session attacks. spread = k (1 to 6) gives adaptive
 * campaigns where one takeover is split over k consecutive sessions, so no single session
 * carries much evidence (used for RQ2).
 */
@Service
public class GeneratorService {

    private static final String[] REGIONS = {"Delhi", "Mumbai", "Bengaluru", "Kolkata", "Chennai", "Hyderabad"};

    private final AppUserRepository userRepo;
    private final BankEventRepository eventRepo;
    private final KafkaTemplate<String, String> kafka;

    public GeneratorService(AppUserRepository userRepo, BankEventRepository eventRepo,
                            KafkaTemplate<String, String> kafka) {
        this.userRepo = userRepo;
        this.eventRepo = eventRepo;
        this.kafka = kafka;
    }

    public String generate(int userCount, int days, long seed, double overlap, double attackRate) {
        return generate(userCount, days, seed, overlap, attackRate, 0, 0);
    }

    public String generate(int userCount, int days, long seed, double overlap, double attackRate, int spread, int cloned) {
        spread = Math.max(0, Math.min(6, spread));
        overlap = Math.max(0.0, Math.min(1.0, overlap));
        attackRate = Math.max(0.0, Math.min(0.5, attackRate));

        eventRepo.deleteAllInBatch();
        userRepo.deleteAllInBatch();

        Random rnd = new Random(seed);
        List<AppUser> users = new ArrayList<>();
        for (int i = 0; i < userCount; i++) {
            AppUser u = new AppUser();
            u.setHomeRegion(REGIONS[rnd.nextInt(REGIONS.length)]);
            u.setUsualLoginHour(8 + rnd.nextInt(12));
            u.setAvgTransferAmount(2000 + rnd.nextInt(8000));
            u.setAccountBalance(50000 + rnd.nextInt(150000));
            u = userRepo.save(u);
            u.setKnownDevices("dev-" + u.getId() + "-a,dev-" + u.getId() + "-b");
            u.setRegularBeneficiaries("ben-" + u.getId() + "-1,ben-" + u.getId() + "-2");
            userRepo.save(u);
            users.add(u);
        }

        List<BankEvent> events = new ArrayList<>();
        LocalDateTime start = LocalDateTime.of(2026, 1, 1, 0, 0);
        int normalSessions = 0;
        int attackSessions = 0;

        for (AppUser u : users) {
            for (int d = 0; d < days; d++) {
                if (rnd.nextDouble() < 0.5) {
                    LocalDateTime t = start.plusDays(d).plusHours(u.getUsualLoginHour()).plusMinutes(rnd.nextInt(60));
                    normalSession(u, t, rnd, events, overlap);
                    normalSessions++;
                }
                if (d > 5 && rnd.nextDouble() < attackRate) {
                    if (spread >= 1) {
                        adaptiveCampaign(u, start.plusDays(d), rnd, events, d, spread, cloned == 1);
                        attackSessions += spread;
                    } else {
                        LocalDateTime t = start.plusDays(d).plusHours(rnd.nextInt(24)).plusMinutes(rnd.nextInt(60));
                        attackSession(u, t, rnd, events, d, overlap);
                        attackSessions++;
                    }
                }
            }
        }

        // events go to Kafka, keyed by user id so each user's events stay in one partition, in order.
        // BankEventConsumer reads them back and stores them in the bank_event table.
        for (BankEvent e : events) {
            kafka.send(BankEventConsumer.TOPIC, String.valueOf(e.getUserId()), BankEventConsumer.encode(e));
        }
        kafka.flush();
        return "users=" + userCount + ", days=" + days + ", seed=" + seed + ", overlap=" + overlap
                + ", attackRate=" + attackRate + ", spread=" + spread + ", cloned=" + cloned + ", normalSessions=" + normalSessions
                + ", attackSessions=" + attackSessions + ", events published to Kafka=" + events.size()
                + ". Wait until the Spring log stops printing 'Stored ... events from Kafka', then call /sessionize.";
    }

    private static double lerp(double low, double high, double t) {
        return low + (high - low) * t;
    }

    private String[] devices(AppUser u) {
        return u.getKnownDevices().split(",");
    }

    private String[] beneficiaries(AppUser u) {
        return u.getRegularBeneficiaries().split(",");
    }

    private BankEvent ev(AppUser u, LocalDateTime t, String type, String device, String region,
                         double amount, String ben, String scenario, String campaign) {
        BankEvent e = new BankEvent();
        e.setUserId(u.getId());
        e.setEventTime(t);
        e.setEventType(type);
        e.setDeviceId(device);
        e.setRegion(region);
        e.setIpAddress("10." + (Math.abs(region.hashCode()) % 200) + ".0." + (u.getId() % 250));
        e.setAmount(amount);
        e.setBeneficiaryId(ben);
        e.setScenario(scenario);
        e.setCampaignId(campaign);
        return e;
    }

    private void normalSession(AppUser u, LocalDateTime t, Random rnd, List<BankEvent> out, double o) {
        String device = devices(u)[rnd.nextInt(2)];
        String region = u.getHomeRegion();
        String scenario = "NORMAL";

        // one kind of benign irregularity at most per session; the rates grow with the overlap level
        double tNewDevice = lerp(0.02, 0.07, o);
        double tTravel = tNewDevice + lerp(0.02, 0.07, o);
        double tFailed = tTravel + lerp(0.002, 0.03, o);
        double tNewBen = tFailed + lerp(0.002, 0.02, o);
        double tOddHour = tNewBen + lerp(0.0, 0.03, o);

        double r = rnd.nextDouble();
        if (r < tNewDevice) {
            device = "dev-" + u.getId() + "-new" + rnd.nextInt(1000);
            scenario = "NORMAL_NEW_DEVICE";
        } else if (r < tTravel) {
            region = REGIONS[rnd.nextInt(REGIONS.length)];
            scenario = "NORMAL_TRAVEL";
        } else if (r < tFailed) {
            scenario = "NORMAL_FAILED_LOGINS";
        } else if (r < tNewBen) {
            scenario = "NORMAL_NEW_BENEFICIARY";
        } else if (r < tOddHour) {
            int shift = 5 + rnd.nextInt(5);
            t = t.plusHours(rnd.nextBoolean() ? shift : -shift);
            scenario = "NORMAL_ODD_HOUR";
        }

        if (scenario.equals("NORMAL_FAILED_LOGINS")) {
            int fails = 3 + rnd.nextInt(2);
            for (int i = 0; i < fails; i++) {
                out.add(ev(u, t, "LOGIN_FAILED", device, region, 0, null, scenario, null));
                t = t.plusSeconds(15);
            }
        } else if (rnd.nextDouble() < 0.1) {
            out.add(ev(u, t, "LOGIN_FAILED", device, region, 0, null, scenario, null));
            t = t.plusSeconds(20);
        }
        out.add(ev(u, t, "LOGIN_SUCCESS", device, region, 0, null, scenario, null));
        t = t.plusMinutes(1);
        out.add(ev(u, t, "VIEW_BALANCE", device, region, 0, null, scenario, null));

        boolean newBenSession = scenario.equals("NORMAL_NEW_BENEFICIARY");
        if (newBenSession) {
            // paying a new person, for example a new landlord or a shop
            t = t.plusMinutes(1);
            String newBen = "ben-" + u.getId() + "-new" + rnd.nextInt(10000);
            out.add(ev(u, t, "ADD_BENEFICIARY", device, region, 0, newBen, scenario, null));
            if (rnd.nextDouble() < 0.7) {
                t = t.plusMinutes(1);
                double amount = u.getAvgTransferAmount() * (2 + 3 * rnd.nextDouble());
                out.add(ev(u, t, "TRANSFER", device, region, amount, newBen, scenario, null));
            }
        } else if (rnd.nextDouble() < 0.4) {
            t = t.plusMinutes(2);
            double amount = u.getAvgTransferAmount() * (0.5 + rnd.nextDouble());
            String ben = beneficiaries(u)[rnd.nextInt(2)];
            if (scenario.equals("NORMAL_NEW_DEVICE") && rnd.nextDouble() < lerp(0.0, 0.35, o)) {
                // new phone and a big purchase on the same day
                amount = u.getAvgTransferAmount() * (3 + 3 * rnd.nextDouble());
            } else if (rnd.nextDouble() < lerp(0.01, 0.05, o)) {
                amount = u.getAvgTransferAmount() * 3;
                if (scenario.equals("NORMAL")) scenario = "NORMAL_LARGE_TRANSFER";
            }
            out.add(ev(u, t, "TRANSFER", device, region, amount, ben, scenario, null));
        }
        t = t.plusMinutes(2);
        out.add(ev(u, t, "LOGOUT", device, region, 0, null, scenario, null));
    }

    /**
     * Adaptive attacker: the same total evidence (3 failed logins, one new beneficiary, four transfers of
     * about twice the usual amount) is spread over k sessions on consecutive days. The attacker uses one
     * new device but spoofs the victim's home region and logs in shortly after the victim's usual hour,
     * so every single session looks like a mildly unusual but plausible one.
     * With cloned = true the attacker even controls one of the victim's known devices (for example through
     * malware or a SIM swap), so the device feature gives no signal at all.
     */
    private void adaptiveCampaign(AppUser u, LocalDateTime day, Random rnd, List<BankEvent> out, int dayIndex,
                                  int k, boolean cloned) {
        String sc = "ADAPTIVE_TAKEOVER";
        String campaign = "camp-" + u.getId() + "-" + dayIndex + "-ad";
        String dev = "dev-attacker-" + rnd.nextInt(100000);
        if (cloned) dev = devices(u)[0];
        String region = u.getHomeRegion();
        int benSession = (k - 1) / 2;
        String newBen = "ben-new-" + rnd.nextInt(100000);
        int[] transfersIn = new int[k];
        for (int i = 0; i < 4; i++) transfersIn[benSession + (i % (k - benSession))]++;

        LocalDateTime base = day;
        for (int j = 0; j < k; j++) {
            LocalDateTime t = base.toLocalDate().atStartOfDay().plusHours(u.getUsualLoginHour())
                    .plusMinutes(75 + rnd.nextInt(90));
            for (int f = 0; f < 3; f++) {
                if (f % k == j) {
                    out.add(ev(u, t, "LOGIN_FAILED", dev, region, 0, null, sc, campaign));
                    t = t.plusSeconds(15);
                }
            }
            out.add(ev(u, t, "LOGIN_SUCCESS", dev, region, 0, null, sc, campaign));
            t = t.plusMinutes(1);
            out.add(ev(u, t, "VIEW_BALANCE", dev, region, 0, null, sc, campaign));
            if (j == benSession) {
                t = t.plusMinutes(1);
                out.add(ev(u, t, "ADD_BENEFICIARY", dev, region, 0, newBen, sc, campaign));
            }
            for (int i = 0; i < transfersIn[j]; i++) {
                t = t.plusMinutes(1);
                double amount = u.getAvgTransferAmount() * (1.8 + 0.4 * rnd.nextDouble());
                out.add(ev(u, t, "TRANSFER", dev, region, amount, newBen, sc, campaign));
            }
            t = t.plusMinutes(1);
            out.add(ev(u, t, "LOGOUT", dev, region, 0, null, sc, campaign));
            base = base.plusDays(1 + rnd.nextInt(2));
        }
    }

    private void attackSession(AppUser u, LocalDateTime t, Random rnd, List<BankEvent> out, int dayIndex, double o) {
        int type = rnd.nextInt(4);
        String attDevice = "dev-attacker-" + rnd.nextInt(10000);
        String attRegion = REGIONS[rnd.nextInt(REGIONS.length)];
        String campaign = "camp-" + u.getId() + "-" + dayIndex;
        // stealthy variants become more common with the overlap level
        boolean stealthy = rnd.nextDouble() < 0.6 * o;
        if (stealthy) {
            // a careful attacker logs in around the victim's usual hour instead of at a random time
            t = t.toLocalDate().atStartOfDay().plusHours(u.getUsualLoginHour()).plusMinutes(rnd.nextInt(120) - 30);
        }

        switch (type) {
            case 0 -> { // account takeover
                String sc = "ACCOUNT_TAKEOVER";
                int fails = stealthy ? 1 + rnd.nextInt(2) : 3;
                double mult = stealthy ? 3 + 2 * rnd.nextDouble() : 8;
                for (int i = 0; i < fails; i++) {
                    out.add(ev(u, t, "LOGIN_FAILED", attDevice, attRegion, 0, null, sc, campaign));
                    t = t.plusSeconds(15);
                }
                out.add(ev(u, t, "LOGIN_SUCCESS", attDevice, attRegion, 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "TRANSFER", attDevice, attRegion, u.getAvgTransferAmount() * mult, "ben-attacker-" + rnd.nextInt(100), sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "LOGOUT", attDevice, attRegion, 0, null, sc, campaign));
            }
            case 1 -> { // brute-force-like access
                String sc = "BRUTE_FORCE_LIKE";
                String dev = devices(u)[0];
                int fails = stealthy ? 3 + rnd.nextInt(2) : 8;
                for (int i = 0; i < fails; i++) {
                    out.add(ev(u, t, "LOGIN_FAILED", dev, u.getHomeRegion(), 0, null, sc, campaign));
                    t = t.plusSeconds(10);
                }
                out.add(ev(u, t, "LOGIN_SUCCESS", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "VIEW_BALANCE", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "LOGOUT", dev, u.getHomeRegion(), 0, null, sc, campaign));
            }
            case 2 -> { // new beneficiary and large transfer
                String sc = "NEW_BENEFICIARY_LARGE_TRANSFER";
                String dev = devices(u)[0];
                double mult = stealthy ? 3 + 1.5 * rnd.nextDouble() : 10;
                out.add(ev(u, t, "LOGIN_SUCCESS", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(1);
                String newBen = "ben-new-" + rnd.nextInt(10000);
                out.add(ev(u, t, "ADD_BENEFICIARY", dev, u.getHomeRegion(), 0, newBen, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "TRANSFER", dev, u.getHomeRegion(), u.getAvgTransferAmount() * mult, newBen, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "LOGOUT", dev, u.getHomeRegion(), 0, null, sc, campaign));
            }
            default -> { // impossible travel: two logins from far regions within minutes
                String sc = "IMPOSSIBLE_TRAVEL";
                String dev = devices(u)[0];
                double mult = stealthy ? 3 : 5;
                out.add(ev(u, t, "LOGIN_SUCCESS", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "VIEW_BALANCE", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "LOGOUT", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(10);
                String far = u.getHomeRegion().equals("Delhi") ? "Chennai" : "Delhi";
                out.add(ev(u, t, "LOGIN_SUCCESS", attDevice, far, 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "TRANSFER", attDevice, far, u.getAvgTransferAmount() * mult, "ben-attacker-" + rnd.nextInt(100), sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "LOGOUT", attDevice, far, 0, null, sc, campaign));
            }
        }
    }
}
