package com.codyverse.server.global.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
class SessionConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ThreadPoolTaskScheduler sessionScheduler(Clock clock) {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("session-expiry-");
        scheduler.setClock(clock);
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }

    @Bean
    ThreadPoolTaskScheduler harborGraceScheduler(Clock clock) {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("harbor-grace-");
        scheduler.setClock(clock);
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }
}
