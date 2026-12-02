package com.sentinelpay.sentinelpay.service;

import com.sentinelpay.sentinelpay.model.BankEvent;
import com.sentinelpay.sentinelpay.repository.BankEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads bank events from the Kafka topic and stores them in the bank_event table.
 * Events travel as one tab-separated line each (no JSON library needed, so no version issues).
 */
@Service
public class BankEventConsumer {

    public static final String TOPIC = "bank-events";
    private static final Logger log = LoggerFactory.getLogger(BankEventConsumer.class);

    private final BankEventRepository eventRepo;
    private final LiveSessionService liveSessions;

    public BankEventConsumer(BankEventRepository eventRepo, LiveSessionService liveSessions) {
        this.eventRepo = eventRepo;
        this.liveSessions = liveSessions;
    }

    @KafkaListener(topics = TOPIC, batch = "true")
    public void consume(List<String> messages) {
        List<BankEvent> batch = new ArrayList<>(messages.size());
        for (String m : messages) {
            batch.add(decode(m));
        }
        eventRepo.saveAll(batch);
        log.info("Stored {} events from Kafka", batch.size());

        // a LOGOUT from the mini-bank closes that user's live session, which is then scored right away
        for (BankEvent e : batch) {
            if ("LOGOUT".equals(e.getEventType()) && SessionizationService.LIVE.equals(e.getScenario())) {
                try {
                    liveSessions.onLogout(e);
                } catch (Exception ex) {
                    log.warn("Could not close live session for user {}: {}", e.getUserId(), ex.getMessage());
                }
            }
        }
    }

    public static String encode(BankEvent e) {
        return String.join("\t",
                String.valueOf(e.getUserId()),
                e.getEventTime().toString(),
                e.getEventType(),
                nz(e.getDeviceId()),
                nz(e.getRegion()),
                nz(e.getIpAddress()),
                String.valueOf(e.getAmount()),
                nz(e.getBeneficiaryId()),
                nz(e.getScenario()),
                nz(e.getCampaignId()));
    }

    public static BankEvent decode(String line) {
        String[] f = line.split("\t", -1);
        BankEvent e = new BankEvent();
        e.setUserId(Long.parseLong(f[0]));
        e.setEventTime(LocalDateTime.parse(f[1]));
        e.setEventType(f[2]);
        e.setDeviceId(f[3]);
        e.setRegion(f[4]);
        e.setIpAddress(f[5]);
        e.setAmount(Double.parseDouble(f[6]));
        e.setBeneficiaryId(f[7].isEmpty() ? null : f[7]);
        e.setScenario(f[8]);
        e.setCampaignId(f[9].isEmpty() ? null : f[9]);
        return e;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
