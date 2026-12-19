package com.jingjia.server.order.quote;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class QuoteExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(QuoteExpiryScheduler.class);

    private final QuoteExpiryService service;

    public QuoteExpiryScheduler(QuoteExpiryService service) {
        this.service = service;
    }

    @Scheduled(
            fixedDelayString = "${jingjia.tasks.quote-expiry-tick:30s}",
            initialDelayString = "${jingjia.tasks.quote-expiry-initial-delay:10s}")
    public void run() {
        int changed = service.scan();
        if (changed > 0) {
            log.info("报价过期扫描已终止报价数={}", changed);
        }
    }
}
