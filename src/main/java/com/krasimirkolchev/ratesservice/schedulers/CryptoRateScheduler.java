package com.krasimirkolchev.ratesservice.schedulers;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "rates.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class CryptoRateScheduler {
    private final CryptoRatesUpdateCoordinator updateCoordinator;

    @Autowired
    public CryptoRateScheduler(CryptoRatesUpdateCoordinator updateCoordinator) {
        this.updateCoordinator = updateCoordinator;
    }

    @Scheduled(fixedDelayString = "${crypto.scheduler.fixed-delay}")
    public void update() {
        updateCoordinator.update();
    }
}
