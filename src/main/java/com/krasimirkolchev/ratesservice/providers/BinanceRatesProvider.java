
package com.krasimirkolchev.ratesservice.providers;

import com.binance.connector.client.common.ApiResponse;
import com.binance.connector.client.spot.rest.api.SpotRestApi;
import com.binance.connector.client.spot.rest.model.SymbolStatus;
import com.binance.connector.client.spot.rest.model.Symbols;
import com.binance.connector.client.spot.rest.model.TickerPriceResponse;
import com.binance.connector.client.spot.rest.model.TickerPriceResponse2;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krasimirkolchev.apicommon.dto.CryptoAsset;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.apicommon.loader.CryptoAssetLoader;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.exception.RatesProviderUnavailableException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
public class BinanceRatesProvider implements CryptoRatesProvider {
    private static final String PROVIDER = "binance";
    @Value("${binance.conversion.symbol}")
    private String conversionSymbol;
    @Value("${binance.default.fiat}")
    private String defaultFiat;
    @Value("${rates.storage.scale}")
    private int storageScale;
    private final CryptoAssetLoader cryptoAssetLoader;
    private final SpotRestApi spotRestApi;
    private final ObjectMapper objectMapper;

    @Autowired
    public BinanceRatesProvider(
            CryptoAssetLoader cryptoAssetLoader,
            SpotRestApi spotRestApi,
            ObjectMapper objectMapper) {
        this.cryptoAssetLoader = cryptoAssetLoader;
        this.spotRestApi = spotRestApi;
        this.objectMapper = objectMapper;
    }

    @Override
    public String getProvider() {
        return PROVIDER;
    }

    @Override
    @Retry(name = "cryptoRates")
    @CircuitBreaker(name = "cryptoRates", fallbackMethod = "fallback")
    public List<CurrencyRate> fetchRates() {
        List<CryptoAsset> cryptoAssets = cryptoAssetLoader.getAllCryptoAssets();
        String conversionPair = conversionSymbol + defaultFiat;

        List<String> symbols = cryptoAssets.stream()
                .filter(asset -> !asset.symbol().equals(conversionSymbol))
                .map(asset -> asset.symbol() + conversionSymbol)
                .collect(Collectors.toList());

        symbols.add(conversionPair);

        try {
            String symbolsJson = objectMapper.writeValueAsString(symbols);
            Symbols binanceSymbols = Symbols.fromJson(symbolsJson);

            ApiResponse<TickerPriceResponse> response =
                    spotRestApi.tickerPrice(null, binanceSymbols, SymbolStatus.TRADING);

            validateResponse(response);

            TickerPriceResponse2 tickerPriceResponse2 = response.getData().getTickerPriceResponse2();

            if (tickerPriceResponse2 == null || tickerPriceResponse2.isEmpty()) {
                throw new RatesProviderUnavailableException("Binance returned no ticker prices");
            }

            Instant timestamp = Instant.now();

            Map<String, CryptoAsset> assetsBySymbol = cryptoAssets.stream()
                    .collect(Collectors.toMap(
                            asset -> asset.symbol() + conversionSymbol,
                            Function.identity(),
                            (first, second) -> first));

            BigDecimal conversionPairPrice = tickerPriceResponse2.stream()
                    .filter(ticker -> conversionPair.equals(ticker.getSymbol()))
                    .map(ticker -> new BigDecimal(ticker.getPrice()))
                    .findFirst()
                    .orElseThrow(() -> new RatesProviderUnavailableException("Binance did not return " + conversionPair));

            CurrencyRate conversionPairRate = new CurrencyRate(
                    defaultFiat,
                    conversionSymbol,
                    BigDecimal.ONE.divide(conversionPairPrice, storageScale, RoundingMode.HALF_UP),
                    RateStatus.FRESH,
                    PROVIDER,
                    timestamp
            );

            List<CurrencyRate> currencyRates = tickerPriceResponse2.stream()
                    .filter(ticker -> ticker.getSymbol() != null)
                    .filter(ticker -> ticker.getPrice() != null)
                    .filter(ticker -> !conversionPair.equals(ticker.getSymbol()))
                    .filter(ticker -> assetsBySymbol.containsKey(ticker.getSymbol()))
                    .map(ticker -> {
                        CryptoAsset asset = assetsBySymbol.get(ticker.getSymbol());

                        BigDecimal conversionPrice = new BigDecimal(ticker.getPrice());

                        BigDecimal usdPrice = conversionPrice.multiply(conversionPairPrice);

                        BigDecimal rate = BigDecimal.ONE.divide(
                                usdPrice,
                                storageScale,
                                RoundingMode.HALF_UP
                        );

                        return new CurrencyRate(
                                defaultFiat,
                                asset.symbol(),
                                rate,
                                RateStatus.FRESH,
                                PROVIDER,
                                timestamp
                        );
                    })
                    .collect(Collectors.toList());

            currencyRates.add(conversionPairRate);

            return currencyRates;

        } catch (IOException e) {
            throw new RatesProviderUnavailableException("Failed to fetch Binance rates", e);
        }
    }

    private void validateResponse(ApiResponse<TickerPriceResponse> response) {
        if (response == null || response.getData() == null) {
            throw new RatesProviderUnavailableException("Empty response from Binance");
        }
    }

    public List<CurrencyRate> fallback(Exception e) {
        throw new RatesProviderUnavailableException("Binance provider unavailable", e);
    }
}
