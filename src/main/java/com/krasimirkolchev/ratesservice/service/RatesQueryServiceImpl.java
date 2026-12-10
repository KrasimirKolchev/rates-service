package com.krasimirkolchev.ratesservice.service;

import com.krasimirkolchev.apicommon.dto.BatchConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.ratesservice.cache.RatesCache;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.exception.InvalidProviderException;
import com.krasimirkolchev.ratesservice.exception.RateNotFoundException;
import com.krasimirkolchev.ratesservice.persistence.*;
import com.krasimirkolchev.ratesservice.providers.RatesRouting;
import com.krasimirkolchev.ratesservice.utils.RatesFreshnessPolicy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Slf4j
@Service
public class RatesQueryServiceImpl implements RatesQueryService {
    private final RatesPersistence fiatRatesPersistence;
    private final RatesPersistence cryptoRatesPersistence;
    private final RatesCache ratesCache;
    private final ConversionService conversionService;
    private final RatesFreshnessPolicy ratesFreshnessPolicy;
    private final RatesRouting ratesRouting;

    @Autowired
    public RatesQueryServiceImpl(
            FiatRatesPersistence fiatRatesPersistence,
            CryptoRatesPersistence cryptoRatesPersistence,
            RatesCache ratesCache,
            ConversionService conversionService,
            RatesFreshnessPolicy ratesFreshnessPolicy,
            RatesRouting ratesRouting) {
        this.fiatRatesPersistence = fiatRatesPersistence;
        this.cryptoRatesPersistence = cryptoRatesPersistence;
        this.ratesCache = ratesCache;
        this.conversionService = conversionService;
        this.ratesFreshnessPolicy = ratesFreshnessPolicy;
        this.ratesRouting = ratesRouting;
    }

    @Override
    public CurrencyRate getRate(String base, String quote, String provider) {
        String from = base.trim().toUpperCase();
        String to = quote.trim().toUpperCase();

        String requested = (provider == null || provider.isBlank()) ? null : provider.trim().toLowerCase();

        requireSupported(from);
        requireSupported(to);

        if (from.equals(to)) {
            return new CurrencyRate(from, to, BigDecimal.ONE, RateStatus.FRESH, "identity", Instant.now());
        }

        boolean cryptoInvolved = ratesRouting.isCrypto(from) || ratesRouting.isCrypto(to);

        if (!cryptoInvolved) {
            if (requested != null && !requested.equals(ratesRouting.fiatProvider())) {
                log.error("Fiat pairs are served by {} only", ratesRouting.fiatProvider());
                throw new InvalidProviderException(
                        "Fiat pairs are served by '%s' only".formatted(ratesRouting.fiatProvider()));
            }
            return cross(null, from, to);
        }

        if (requested != null) {
            if (!ratesRouting.isCryptoProvider(requested)) {
                log.error("{} is not a crypto provider {}", requested, ratesRouting.cryptoProviders());
                throw new InvalidProviderException(
                        "'%s' is not a crypto provider %s".formatted(requested, ratesRouting.cryptoProviders()));
            }
            return cross(requested, from, to);
        }

        RateNotFoundException last = null;
        for (String candidate : ratesRouting.cryptoProviders()) {
            try {
                return cross(candidate, from, to);
            } catch (RateNotFoundException e) {
                log.warn("Provider {} cannot price {}:{} - {}", candidate, from, to, e.getMessage());
                last = e;
            }
        }
        throw last;
    }

    @Override
    public List<ConversionResponse> batchConvert(BatchConversionRequest requests, String provider) {
        Map<String, CurrencyRate> resolved = new HashMap<>();
        return requests.conversionRequests().stream()
                .map(r -> {
                    String key = r.fromCurrency().trim().toUpperCase() + ":" + r.toCurrency().trim().toUpperCase();
                    CurrencyRate rate = resolved.computeIfAbsent(
                            key,
                            k -> getRate(r.fromCurrency(), r.toCurrency(), provider));
                    return conversionService.convert(rate, r.amount());
                })
                .toList();
    }

    @Override
    public Map<RateType, Map<String, List<CurrencyRate>>> getAllRates() {
        return ratesCache.getAllRates();
    }

    private CurrencyRate cross(String provider, String from, String to) {
        return conversionService.crossRate(getUsdRate(from, provider), getUsdRate(to, provider), from, to);
    }

    private CurrencyRate getUsdRate(String currency, String provider) {
        if ("USD".equals(currency)) {
            return new CurrencyRate("USD", "USD", BigDecimal.ONE, RateStatus.FRESH, null, Instant.now());
        }

        boolean crypto = ratesRouting.isCrypto(currency);
        RateType type = crypto ? RateType.CRYPTO : RateType.FIAT;
        String providerName = crypto ? provider : ratesRouting.fiatProvider();
        RatesPersistence persistence = crypto ? cryptoRatesPersistence : fiatRatesPersistence;

        CurrencyRate rate = ratesCache.get(providerName, "USD", currency)
                .or(() -> persistence.findActive(providerName, "USD", currency))
                .orElseThrow(() -> new RateNotFoundException(
                        "No %s rate for USD/%s".formatted(providerName, currency)));

        return applyFreshness(rate, type);
    }

    private CurrencyRate applyFreshness(CurrencyRate rate, RateType type) {
        if (ratesFreshnessPolicy.isFresh(rate, type)) {
            rate.setRateStatus(RateStatus.FRESH);
        } else if (ratesFreshnessPolicy.isStale(rate, type)) {
            rate.setRateStatus(RateStatus.STALE);
        } else {
            throw new RateNotFoundException("Rate expired for " + rate.getQuote());
        }
        return rate;
    }

    private void requireSupported(String currency) {
        if (!ratesRouting.isCrypto(currency) && !ratesRouting.isFiat(currency)) {
            throw new RateNotFoundException("Unsupported currency: " + currency);
        }
    }
}
