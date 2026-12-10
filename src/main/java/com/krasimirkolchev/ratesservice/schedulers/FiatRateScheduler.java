package com.krasimirkolchev.ratesservice.schedulers;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "rates.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class FiatRateScheduler {
    private final FiatRatesUpdateCoordinator updateCoordinator;

    @Autowired
    public FiatRateScheduler(FiatRatesUpdateCoordinator updateCoordinator) {
        this.updateCoordinator = updateCoordinator;
    }

    @Scheduled(fixedDelayString = "${fiat.scheduler.fixed-delay}")
    public void update() {
        updateCoordinator.update();
    }
}
