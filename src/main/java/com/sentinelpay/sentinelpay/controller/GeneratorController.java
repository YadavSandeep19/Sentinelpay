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

    @GetMapping("/generate")
    public String generate(@RequestParam(defaultValue = "200") int users,
                           @RequestParam(defaultValue = "60") int days,
                           @RequestParam(defaultValue = "42") long seed) {
        return generatorService.generate(users, days, seed);
    }
}