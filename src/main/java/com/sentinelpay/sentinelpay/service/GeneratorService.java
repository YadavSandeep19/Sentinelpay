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

    public String generate(int userCount, int days, long seed) {
        eventRepo.deleteAll();
        userRepo.deleteAll();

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
                    normalSession(u, t, rnd, events);
                    normalSessions++;
                }
                if (d > 5 && rnd.nextDouble() < 0.03) {
                    LocalDateTime t = start.plusDays(d).plusHours(rnd.nextInt(24)).plusMinutes(rnd.nextInt(60));
                    attackSession(u, t, rnd, events, d);
                    attackSessions++;
                }
            }
        }

        // events go to Kafka, keyed by user id so each user's events stay in one partition, in order.
        // BankEventConsumer reads them back and stores them in the bank_event table.
        for (BankEvent e : events) {
            kafka.send(BankEventConsumer.TOPIC, String.valueOf(e.getUserId()), BankEventConsumer.encode(e));
        }
        kafka.flush();
        return "users=" + userCount + ", normalSessions=" + normalSessions
                + ", attackSessions=" + attackSessions + ", events published to Kafka=" + events.size()
                + ". Wait a few seconds for the consumer to store them, then call /sessionize.";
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

    private void normalSession(AppUser u, LocalDateTime t, Random rnd, List<BankEvent> out) {
        String device = devices(u)[rnd.nextInt(2)];
        String region = u.getHomeRegion();
        String scenario = "NORMAL";

        // benign irregularities (overlap level)
        double r = rnd.nextDouble();
        if (r < 0.04) {
            device = "dev-" + u.getId() + "-new" + rnd.nextInt(1000);
            scenario = "NORMAL_NEW_DEVICE";
        } else if (r < 0.08) {
            region = REGIONS[rnd.nextInt(REGIONS.length)];
            scenario = "NORMAL_TRAVEL";
        }

        if (rnd.nextDouble() < 0.1) {
            out.add(ev(u, t, "LOGIN_FAILED", device, region, 0, null, scenario, null));
            t = t.plusSeconds(20);
        }
        out.add(ev(u, t, "LOGIN_SUCCESS", device, region, 0, null, scenario, null));
        t = t.plusMinutes(1);
        out.add(ev(u, t, "VIEW_BALANCE", device, region, 0, null, scenario, null));

        if (rnd.nextDouble() < 0.4) {
            t = t.plusMinutes(2);
            double amount = u.getAvgTransferAmount() * (0.5 + rnd.nextDouble());
            String ben = beneficiaries(u)[rnd.nextInt(2)];
            if (rnd.nextDouble() < 0.05) {
                amount = u.getAvgTransferAmount() * 3;
                scenario = "NORMAL_LARGE_TRANSFER";
            }
            out.add(ev(u, t, "TRANSFER", device, region, amount, ben, scenario, null));
        }
        t = t.plusMinutes(2);
        out.add(ev(u, t, "LOGOUT", device, region, 0, null, scenario, null));
    }

    private void attackSession(AppUser u, LocalDateTime t, Random rnd, List<BankEvent> out, int dayIndex) {
        int type = rnd.nextInt(4);
        String attDevice = "dev-attacker-" + rnd.nextInt(10000);
        String attRegion = REGIONS[rnd.nextInt(REGIONS.length)];
        String campaign = "camp-" + u.getId() + "-" + dayIndex;

        switch (type) {
            case 0 -> { // account takeover
                String sc = "ACCOUNT_TAKEOVER";
                for (int i = 0; i < 3; i++) {
                    out.add(ev(u, t, "LOGIN_FAILED", attDevice, attRegion, 0, null, sc, campaign));
                    t = t.plusSeconds(15);
                }
                out.add(ev(u, t, "LOGIN_SUCCESS", attDevice, attRegion, 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "TRANSFER", attDevice, attRegion, u.getAvgTransferAmount() * 8, "ben-attacker-" + rnd.nextInt(100), sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "LOGOUT", attDevice, attRegion, 0, null, sc, campaign));
            }
            case 1 -> { // brute-force-like access
                String sc = "BRUTE_FORCE_LIKE";
                String dev = devices(u)[0];
                for (int i = 0; i < 8; i++) {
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
                out.add(ev(u, t, "LOGIN_SUCCESS", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(1);
                String newBen = "ben-new-" + rnd.nextInt(10000);
                out.add(ev(u, t, "ADD_BENEFICIARY", dev, u.getHomeRegion(), 0, newBen, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "TRANSFER", dev, u.getHomeRegion(), u.getAvgTransferAmount() * 10, newBen, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "LOGOUT", dev, u.getHomeRegion(), 0, null, sc, campaign));
            }
            default -> { // impossible travel: two logins from far regions within minutes
                String sc = "IMPOSSIBLE_TRAVEL";
                String dev = devices(u)[0];
                out.add(ev(u, t, "LOGIN_SUCCESS", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "VIEW_BALANCE", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "LOGOUT", dev, u.getHomeRegion(), 0, null, sc, campaign));
                t = t.plusMinutes(10);
                String far = u.getHomeRegion().equals("Delhi") ? "Chennai" : "Delhi";
                out.add(ev(u, t, "LOGIN_SUCCESS", attDevice, far, 0, null, sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "TRANSFER", attDevice, far, u.getAvgTransferAmount() * 5, "ben-attacker-" + rnd.nextInt(100), sc, campaign));
                t = t.plusMinutes(1);
                out.add(ev(u, t, "LOGOUT", attDevice, far, 0, null, sc, campaign));
            }
        }
    }
}