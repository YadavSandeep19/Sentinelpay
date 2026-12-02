package com.sentinelpay.sentinelpay.controller;

import com.sentinelpay.sentinelpay.service.GeneratorService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GeneratorController {

    private final GeneratorService generatorService;

    public GeneratorController(GeneratorService generatorService) {
        this.generatorService = generatorService;
    }

    /**
     * overlap: 0 = clean data, 1 = normal and attack behaviour overlap strongly.
     * attackRate: chance per user per day of an attack session (0.004 gives roughly 0.5% attack sessions).
     * spread: 0 = usual attack mix, 1 to 6 = adaptive campaign split over that many sessions (RQ2).
     * cloned: 1 = the adaptive attacker uses one of the victim's known devices (no new-device signal).
     */
    @GetMapping("/generate")
    public String generate(@RequestParam(defaultValue = "200") int users,
                           @RequestParam(defaultValue = "60") int days,
                           @RequestParam(defaultValue = "42") long seed,
                           @RequestParam(defaultValue = "0.5") double overlap,
                           @RequestParam(defaultValue = "0.004") double attackRate,
                           @RequestParam(defaultValue = "0") int spread,
                           @RequestParam(defaultValue = "0") int cloned) {
        return generatorService.generate(users, days, seed, overlap, attackRate, spread, cloned);
    }
}
