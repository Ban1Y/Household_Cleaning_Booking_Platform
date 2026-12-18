package com.jingjia.server.cleaner;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class CleanerQualificationExpiryScheduler {

    private final CleanerQualificationService qualificationService;

    public CleanerQualificationExpiryScheduler(CleanerQualificationService qualificationService) {
        this.qualificationService = qualificationService;
    }

    @Scheduled(
            fixedDelayString = "${jingjia.tasks.qualification-expiry-tick:1h}",
            initialDelayString = "${jingjia.tasks.qualification-expiry-initial-delay:10s}")
    public void run() {
        qualificationService.scanExpired();
    }
}
