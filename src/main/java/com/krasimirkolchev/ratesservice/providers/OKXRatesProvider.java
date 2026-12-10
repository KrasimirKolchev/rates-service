package com.krasimirkolchev.ratesservice.providers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krasimirkolchev.apicommon.dto.CryptoAsset;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.apicommon.loader.CryptoAssetLoader;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.dto.okx.OKXMarketResponse;
import com.krasimirkolchev.ratesservice.dto.okx.OKXTicker;
import com.krasimirkolchev.ratesservice.exception.RatesProviderUnavailableException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.HttpHeaders;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
public class OKXRatesProvider implements CryptoRatesProvider {
    private static final String PROVIDER = "okx";
    @Value("${okx.market.tickers.endpoint}")
    private String tickersEndpoint;
    @Value("${okx.default.fiat}")
    private String defaultFiat;
    @Value("${rates.storage.scale}")
    private int storageScale;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final CryptoAssetLoader cryptoAssetLoader;

    @Autowired
    public OKXRatesProvider(RestClient restClient,
                            ObjectMapper objectMapper,
                            CryptoAssetLoader cryptoAssetLoader) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.cryptoAssetLoader = cryptoAssetLoader;
    }

    @Override
    public String getProvider() {
        return PROVIDER;
    }

    @Override
    @Retry(name = "cryptoRates")
    @CircuitBreaker(name = "cryptoRates", fallbackMethod = "fallback")
    public List<CurrencyRate> fetchRates() {
        String uri = UriComponentsBuilder
                .fromUriString(tickersEndpoint)
                .queryParam("quoteCcy", defaultFiat)
                .toUriString();

        String responseContent = restClient.get()
                .uri(uri)
                .header(HttpHeaders.ACCEPT, "application/json")
                .retrieve()
                .body(String.class);

        try {
            OKXMarketResponse response = objectMapper.readValue(
                            responseContent,
                            OKXMarketResponse.class
                    );

            validateResponse(response);

            Map<String, OKXTicker> tickers = response.getData()
                    .stream()
                    .collect(Collectors.toMap(
                            OKXTicker::getInstId,
                            Function.identity()
                    ));

            return cryptoAssetLoader.getAllCryptoAssets()
                    .stream()
                    .map(CryptoAsset::symbol)
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(symbol -> !symbol.isEmpty())
                    .map(String::toUpperCase)
                    .map(symbol -> createRate(symbol, tickers))
                    .filter(Objects::nonNull)
                    .toList();

        } catch (RatesProviderUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new RatesProviderUnavailableException("Failed to parse OKX response", e);
        }
    }

    private CurrencyRate createRate(String symbol, Map<String, OKXTicker> tickers) {
        String instId = "%s-%s".formatted(symbol, defaultFiat);
        OKXTicker ticker = tickers.get(instId);

        if (ticker == null || ticker.getIdxPx() == null || ticker.getIdxPx() == 0) {
            log.warn("OKX ticker missing or invalid for {}", instId);
            return null;
        }

        BigDecimal price = BigDecimal.valueOf(ticker.getIdxPx());
        BigDecimal rate = BigDecimal.ONE.divide(price, storageScale, RoundingMode.HALF_UP);

        return new CurrencyRate(
                defaultFiat,
                symbol,
                rate,
                RateStatus.FRESH,
                PROVIDER,
                Instant.ofEpochMilli(ticker.getTs())
        );
    }

    private void validateResponse(OKXMarketResponse response) {
        if (response == null) {
            throw new RatesProviderUnavailableException("Empty response from OKX");
        }

        if (!"0".equals(response.getCode())) {
            throw new RatesProviderUnavailableException(
                    "OKX returned error: "
                            + response.getCode()
                            + " - "
                            + response.getMsg()
            );
        }

        if (response.getData() == null || response.getData().isEmpty()) {
            throw new RatesProviderUnavailableException("OKX returned no market data");
        }
    }

    public List<CurrencyRate> fallback(Exception e) {
        throw new RatesProviderUnavailableException("OKX provider unavailable", e);
    }
}
