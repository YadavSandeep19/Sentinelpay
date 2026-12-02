package com.sentinelpay.sentinelpay;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Spring Boot only serves index.html for "/", so the mini-bank folder needs its own forward. */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/bank").setViewName("forward:/bank/index.html");
        registry.addViewController("/bank/").setViewName("forward:/bank/index.html");
    }
}
