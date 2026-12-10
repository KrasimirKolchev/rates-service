package com.krasimirkolchev.ratesservice.unitTests;

import com.krasimirkolchev.apicommon.dto.CryptoAsset;
import com.krasimirkolchev.apicommon.loader.CryptoAssetLoader;
import com.krasimirkolchev.ratesservice.providers.RatesRouting;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RatesRoutingTest {
    @Mock
    private CryptoAssetLoader assetLoader;
    private RatesRouting routing;

    @BeforeEach
    void setUp() {
        routing = new RatesRouting(
                assetLoader, "usd, EUR ,gbp", List.of(" CMC", "okx "), " MCC ");
    }

    @ParameterizedTest
    @CsvSource({"BTC,true", "ETH,true", "DOGE,false", "EUR,false", "USD,false"})
    void isCrypto_shouldMatchTheConfiguredSymbols(String currency, boolean expected) {
        when(assetLoader.getAllCryptoAssets()).thenReturn(List.of(
                new CryptoAsset("BTC", "bitcoin"),
                new CryptoAsset("ETH", "ethereum")));

        assertThat(routing.isCrypto(currency)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"USD,true", "EUR,true", "GBP,true", "CZK,false", "BTC,false"})
    void isFiat_shouldMatchTheConfiguredCodes(String currency, boolean expected) {
        assertThat(routing.isFiat(currency)).isEqualTo(expected);
    }

    @Test
    void cryptoProviders_shouldKeepTheConfiguredPriorityOrder() {
        assertThat(routing.cryptoProviders()).containsExactly("cmc", "okx");
    }

    @ParameterizedTest
    @CsvSource({"cmc,true", "okx,true", "mcc,false", "binance,false"})
    void isCryptoProvider_shouldAcceptOnlyConfiguredCryptoProviders(String provider, boolean expected) {
        assertThat(routing.isCryptoProvider(provider)).isEqualTo(expected);
    }

    @Test
    void fiatProvider_shouldBeTrimmedAndLowerCased() {
        assertThat(routing.fiatProvider()).isEqualTo("mcc");
    }

    @Test
    void aCurrencyIsNeverBothCryptoAndFiat() {
        assertThat(List.of("BTC", "ETH", "USD", "EUR", "GBP"))
                .noneMatch(c -> routing.isCrypto(c) && routing.isFiat(c));
    }
}