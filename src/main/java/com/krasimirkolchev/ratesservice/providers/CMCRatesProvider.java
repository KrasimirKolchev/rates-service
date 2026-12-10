package com.krasimirkolchev.ratesservice.providers;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.krasimirkolchev.apicommon.dto.CryptoAsset;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.apicommon.loader.CryptoAssetLoader;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.dto.cmc.ResponseBodyCrypto;
import com.krasimirkolchev.ratesservice.exception.RatesProviderUnavailableException;
import com.krasimirkolchev.ratesservice.utils.LocalDateTimeAdapterCMC;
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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Slf4j
@Component
public class CMCRatesProvider implements CryptoRatesProvider {
    private static final String PROVIDER = "cmc";
    @Value("${coinmarketcap.crypto.map.endpoint}")
    private String mapEndpoint;
    @Value("${coinmarketcap.crypto.quote.endpoint}")
    private String quoteEndpoint;
    @Value("${coinmarketcap.crypto.apikey}")
    private String apiKey;
    @Value("${coinmarketcap.default.fiat}")
    private String defaultFiat;
    @Value("${rates.storage.scale}")
    private int storageScale;
    private final RestClient restClient;
    private final CryptoAssetLoader cryptoAssetLoader;

    @Override
    public String getProvider() {
        return PROVIDER;
    }

    @Autowired
    public CMCRatesProvider(RestClient restClient, CryptoAssetLoader cryptoAssetLoader) {
        this.restClient = restClient;
        this.cryptoAssetLoader = cryptoAssetLoader;
    }

    @Override
    @Retry(name = "cryptoRates")
    @CircuitBreaker(name = "cryptoRates", fallbackMethod = "fallback")
    public List<CurrencyRate> fetchRates() {
        List<CryptoAsset> cryptoAssets = cryptoAssetLoader.getAllCryptoAssets();
        List<String> slugs = cryptoAssets.stream()
                .map(CryptoAsset::slug)
                .toList();

        String uri = UriComponentsBuilder
                .fromUriString(quoteEndpoint)
                .queryParam("slug", String.join(",", slugs))
                .queryParam("convert", defaultFiat)
                .toUriString();

        ResponseBodyCrypto responseBody;

        String responseContent = restClient.get()
                .uri(uri)
                .header(HttpHeaders.ACCEPT, "application/json")
                .header("X-CMC_PRO_API_KEY", apiKey)
                .retrieve()
                .body(String.class);

        Gson gson = new GsonBuilder()
                .registerTypeAdapter(LocalDateTime.class, new LocalDateTimeAdapterCMC())
                .create();

        responseBody = gson.fromJson(responseContent, ResponseBodyCrypto.class);

        validateResponse(responseBody);

        List<CurrencyRate> cryptoRates;

        cryptoRates = responseBody.getData().stream()
                .filter(e -> Byte.valueOf((byte) 1).equals(e.getIs_active()))
                .filter(e -> slugs.contains(e.getSlug()))
                .filter(e -> e.getQuote() != null && !e.getQuote().isEmpty()
                        && e.getQuote().get(0).getPrice() != null && e.getQuote().get(0).getPrice() > 0)
                .map(e -> new CurrencyRate(
                        defaultFiat,
                        e.getSymbol(),
                        BigDecimal.ONE.divide(
                                BigDecimal.valueOf(e.getQuote().get(0).getPrice()),
                                storageScale,
                                RoundingMode.HALF_UP
                        ),
                        RateStatus.FRESH,
                        PROVIDER,
                        responseBody.getStatus().getTimestamp().toInstant(ZoneOffset.UTC)
                ))
                .toList();

        return cryptoRates;
    }

    private void validateResponse(ResponseBodyCrypto responseBody) {
        if (responseBody == null || responseBody.getStatus() == null) {
            throw new RatesProviderUnavailableException("Empty response from CoinMarketCap");
        }

        Integer statusCode = responseBody.getStatus().getError_code();

        if (statusCode != null && statusCode != 0) {
            throw new RatesProviderUnavailableException("CoinMarketCap returned error: " + statusCode
            );
        }

        if (responseBody.getData() == null || responseBody.getData().isEmpty()) {
            throw new RatesProviderUnavailableException("CoinMarketCap returned no crypto data");
        }
    }

    public List<CurrencyRate> fallback(Exception e) {
        throw new RatesProviderUnavailableException("Crypto provider unavailable", e);
    }
}