package com.krasimirkolchev.ratesservice.providers;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.dto.mcc.ResponseBodyFiat;
import com.krasimirkolchev.ratesservice.exception.RatesProviderUnavailableException;
import com.krasimirkolchev.ratesservice.utils.LocalDateTimeAdapterMCC;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Component
public class MCCRatesProvider implements FiatRatesProvider {
    private static final String PROVIDER = "mcc";
    @Value("${moneyconvert.fiat.quote.endpoint}")
    private String fiatRatesEndpoint;
    @Value("${fiat.codes.iso-4217}")
    private String fiatCodesIso;
    private final RestClient restClient;

    @Autowired
    public MCCRatesProvider(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public String getProvider() {
        return PROVIDER;
    }

    @Override
    @Retry(name = "fiatRates")
    @CircuitBreaker(name = "fiatRates", fallbackMethod = "fallback")
    public List<CurrencyRate> fetchRates() {
        ResponseBodyFiat responseBody;

        String responseContent = restClient.get()
                .uri(fiatRatesEndpoint)
                .retrieve()
                .body(String.class);

        Gson gson = new GsonBuilder()
                .registerTypeAdapter(LocalDateTime.class, new LocalDateTimeAdapterMCC())
                .create();

        responseBody = gson.fromJson(responseContent, ResponseBodyFiat.class);

        if (responseBody == null || responseBody.getRates() == null || responseBody.getRates().isEmpty()) {
            throw new RatesProviderUnavailableException("Money Convert unavailable");
        }

        Set<String> fiatCodes = Stream.of(fiatCodesIso.trim().split(",")).collect(Collectors.toSet());
        List<CurrencyRate> rates = responseBody.getRates().entrySet().stream()
                .filter(e -> fiatCodes.contains(e.getKey()))
                .map(e -> new CurrencyRate(
                        responseBody.getBase(),
                        e.getKey(),
                        BigDecimal.valueOf(e.getValue()),
                        RateStatus.FRESH,
                        PROVIDER,
                        responseBody.getTs().toInstant(ZoneOffset.UTC)))
                .toList();

        return rates;
    }

    public List<CurrencyRate> fallback(Exception e) {
        throw new RatesProviderUnavailableException("Fiat rates provider unavailable", e);
    }
}
