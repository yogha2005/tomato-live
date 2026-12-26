package com.tomato.live.rider.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class RiderConfiguration {

    @Bean
    public Clock applicationClock() {
        return Clock.systemUTC();
    }
}