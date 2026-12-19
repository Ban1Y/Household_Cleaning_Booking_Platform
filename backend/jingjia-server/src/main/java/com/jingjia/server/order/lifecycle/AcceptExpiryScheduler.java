package com.jingjia.server.order.lifecycle;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class AcceptExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(AcceptExpiryScheduler.class);

    private final AcceptExpiryService service;

    public AcceptExpiryScheduler(AcceptExpiryService service) {
        this.service = service;
    }

    @Scheduled(
            fixedDelayString = "${jingjia.tasks.accept-expiry-tick:30s}",
            initialDelayString = "${jingjia.tasks.accept-expiry-initial-delay:10s}")
    public void run() {
        int changed = service.scan();
        if (changed > 0) {
            log.info("接单过期扫描已取消订单数={}", changed);
        }
    }
}
