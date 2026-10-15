package com.sentinelpay.sentinelpay.controller;

import com.sentinelpay.sentinelpay.service.SessionizationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SessionController {

    private final SessionizationService sessionizationService;

    public SessionController(SessionizationService sessionizationService) {
        this.sessionizationService = sessionizationService;
    }

    @GetMapping("/sessionize")
    public String sessionize() {
        return sessionizationService.run();
    }
}