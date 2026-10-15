package com.sentinelpay.sentinelpay.controller;

import com.sentinelpay.sentinelpay.service.SessionScoringService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ScoringController {

    private final SessionScoringService scoringService;

    public ScoringController(SessionScoringService scoringService) {
        this.scoringService = scoringService;
    }

    @GetMapping("/score-sessions")
    public String scoreSessions() {
        return scoringService.run();
    }
}
