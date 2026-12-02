package com.sentinelpay.sentinelpay.controller;

import com.sentinelpay.sentinelpay.model.BankSession;
import com.sentinelpay.sentinelpay.repository.BankSessionRepository;
import com.sentinelpay.sentinelpay.service.SessionizationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Writes the stored sessions to a CSV file for the offline experiments in ml/.
 * Same columns as ml/data/sessions.csv. Sessions typed in at the mini-bank (scenario LIVE) are left out.
 */
@RestController
public class ExportController {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final BankSessionRepository sessionRepo;
    private final String exportDir;

    public ExportController(BankSessionRepository sessionRepo,
                            @Value("${export.dir:ml/data}") String exportDir) {
        this.sessionRepo = sessionRepo;
        this.exportDir = exportDir;
    }

    @GetMapping("/export-sessions")
    public String export(@RequestParam(defaultValue = "sessions_new") String name) throws IOException {
        if (!name.matches("[A-Za-z0-9_-]{1,60}")) {
            return "Name can only contain letters, digits, - and _.";
        }
        Path out = Path.of(exportDir, name + ".csv");
        Files.createDirectories(out.toAbsolutePath().getParent());

        List<BankSession> all = sessionRepo.findAll(Sort.by("userId", "startTime"));
        int n = 0;
        try (BufferedWriter w = Files.newBufferedWriter(out)) {
            w.write("id,user_id,start_time,anomalous,scenario,failed_attempts,new_device,new_region,"
                    + "beneficiary_added,action_count,login_hour_deviation,hours_since_prev_session,"
                    + "transfer_count,max_transfer_ratio,campaign_id\n");
            for (BankSession s : all) {
                if (SessionizationService.LIVE.equals(s.getScenario())) continue;
                w.write(String.format(Locale.ROOT, "%d,%d,%s,%b,%s,%d,%b,%b,%b,%d,%d,%.4f,%d,%.6f,%s%n",
                        s.getId(), s.getUserId(), s.getStartTime().format(TS), s.isAnomalous(), s.getScenario(),
                        s.getFailedAttempts(), s.isNewDevice(), s.isNewRegion(), s.isBeneficiaryAdded(),
                        s.getActionCount(), s.getLoginHourDeviation(), s.getHoursSincePrevSession(),
                        s.getTransferCount(), s.getMaxTransferRatio(),
                        s.getCampaignId() == null ? "" : s.getCampaignId()));
                n++;
            }
        }
        return "Exported " + n + " sessions to " + out.toAbsolutePath();
    }
}
