package com.krasimirkolchev.ratesservice.persistence;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class FiatRatesPersistence implements RatesPersistence {
    private final FiatRatesRepository ratesRepository;

    @Autowired
    public FiatRatesPersistence(FiatRatesRepository ratesRepository) {
        this.ratesRepository = ratesRepository;
    }


    @Override
    public Optional<CurrencyRate> findActive(String provider, String base, String quote) {
        return ratesRepository.findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        provider,
                        base,
                        quote,
                        CurrencyState.ACTIVE)
                .map(e -> new CurrencyRate(
                        e.getBase(),
                        e.getQuote(),
                        e.getPrice(),
                        RateStatus.FRESH,
                        e.getProvider(),
                        e.getUpdatedAt()));
    }

    @Override
    @Transactional
    public void replaceAll(String provider, List<CurrencyRate> rates) {
        ratesRepository.deactivateActiveRates(provider);

        List<FiatRatesModel> entities = rates.stream()
                .map(e -> new FiatRatesModel(
                        provider,
                        e.getBase(),
                        e.getQuote(),
                        e.getRate(),
                        e.getTimestamp(),
                        CurrencyState.ACTIVE))
                .toList();

        ratesRepository.saveAllAndFlush(entities);
    }
}
