package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RatesQueryIntegrationTest extends BaseIntegrationTest {

    @BeforeEach
    void seed() {
        saveFiat(createRate("mcc", "USD", "EUR", "0.50"),
                createRate("mcc", "USD", "GBP", "0.80"));
        saveCrypto("cmc", createRate("cmc", "USD", "BTC", "0.000015"),
                createRate("cmc", "USD", "ETH", "0.00043"));
        saveCrypto("okx", createRate("okx", "USD", "BTC", "0.00002"),
                createRate("okx", "USD", "ETH", "0.0004"));
    }

    @Test
    void fiatPair_isServedByMcc() throws Exception {
        CurrencyRate rateResponse = jsonRate("/api/rates/rate/EUR/GBP");

        assertThat(rateResponse.getRate()).isEqualByComparingTo("1.6");
        assertThat(rateResponse.getProvider()).isEqualTo("mcc");
    }

    @Test
    void cryptoPair_withoutProvider_usesCmcForBothLegs() throws Exception {
        CurrencyRate rateResponse = jsonRate("/api/rates/rate/BTC/ETH");

        assertThat(rateResponse.getRate()).isEqualByComparingTo("28.66666667");
        assertThat(rateResponse.getProvider()).isEqualTo("cmc");
    }

    @Test
    void cryptoPair_withExplicitOkx_usesOkxForBothLegs() throws Exception {
        CurrencyRate rateResponse = jsonRate("/api/rates/rate/BTC/ETH?provider=okx");

        assertThat(rateResponse.getRate()).isEqualByComparingTo("20");
        assertThat(rateResponse.getProvider()).isEqualTo("okx");
    }

    @Test
    void fiatToCrypto_usesMccForFiatLegAndRequestedCryptoProvider() throws Exception {
        CurrencyRate rateResponseCmc = jsonRate("/api/rates/rate/GBP/BTC");
        CurrencyRate rateResponseOkx = jsonRate("/api/rates/rate/GBP/BTC?provider=okx");

        assertThat(rateResponseCmc.getRate()).isEqualByComparingTo("0.00001875");
        assertThat(rateResponseCmc.getProvider()).isEqualTo("mcc+cmc");
        assertThat(rateResponseOkx.getRate()).isEqualByComparingTo("0.000025");
        assertThat(rateResponseOkx.getProvider()).isEqualTo("mcc+okx");
    }

    @Test
    void cryptoToFiat_usesRequestedCryptoProviderAndMcc() throws Exception {
        CurrencyRate rateResponse = jsonRate("/api/rates/rate/BTC/EUR?provider=okx");

        assertThat(rateResponse.getRate()).isEqualByComparingTo("25000");
        assertThat(rateResponse.getProvider()).isEqualTo("okx+mcc");
    }

    @Test
    void cryptoPair_fallsBackToOkxAsAWhole_whenCmcLacksOneSymbol() throws Exception {
        saveCrypto(
                "cmc",
                createRate("cmc", "USD", "BTC", "0.000015"));

        CurrencyRate rateResponse = jsonRate("/api/rates/rate/BTC/ETH");

        assertThat(rateResponse.getProvider()).isEqualTo("okx");
        assertThat(rateResponse.getRate()).isEqualByComparingTo("20");
    }

    @Test
    void cryptoPair_neverMixesCmcAndOkx() throws Exception {
        saveCrypto(
                "cmc",
                createRate("cmc", "USD", "BTC", "0.000015"));
        saveCrypto(
                "okx",
                createRate("okx", "USD", "ETH", "0.0004"));

        makeRequest("/api/rates/rate/BTC/ETH").andExpect(status().isNotFound());
    }

    @Test
    void cryptoPair_withExplicitProvider_doesNotFallBack() throws Exception {
        saveCrypto(
                "cmc",
                createRate("cmc", "USD", "BTC", "0.000015"));

        makeRequest("/api/rates/rate/BTC/ETH?provider=cmc").andExpect(status().isNotFound());
    }

    @Test
    void unknownProvider_returns400() throws Exception {
        makeRequest("/api/rates/rate/BTC/ETH?provider=binance").andExpect(status().isBadRequest());
    }

    @Test
    void fiatProviderOnCryptoPair_returns400() throws Exception {
        makeRequest("/api/rates/rate/BTC/ETH?provider=mcc").andExpect(status().isBadRequest());
    }

    @Test
    void sameCurrency_returnsOne() throws Exception {
        CurrencyRate rateResponse = jsonRate("/api/rates/rate/BTC/BTC");

        assertThat(rateResponse.getRate()).isEqualByComparingTo("1");
        assertThat(rateResponse.getProvider()).isEqualTo("identity");
    }

    @Test
    void currenciesAndProviderAreCaseInsensitive() throws Exception {
        CurrencyRate rateResponse = jsonRate("/api/rates/rate/btc/eth?provider=OKX");

        assertThat(rateResponse.getProvider()).isEqualTo("okx");
        assertThat(rateResponse.getRate()).isEqualByComparingTo("20");
    }

    @Test
    void cacheTakesPrecedenceOverDatabase() throws Exception {
        cacheFiat(createRate("mcc", "USD", "EUR", "0.40"));

        CurrencyRate rateResponse = jsonRate("/api/rates/rate/USD/EUR");

        assertThat(rateResponse.getRate()).isEqualByComparingTo("0.4");
    }

    @Test
    void getRate_withoutJwt_returns401() throws Exception {
        mockMvc.perform(get("/api/rates/rate/USD/EUR"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getAll_returnsRatesGroupedByTypeThenProvider() throws Exception {
        cacheFiat(
                createRate("mcc", "USD", "EUR", "0.50"),
                createRate("mcc", "USD", "GBP", "0.80"));
        cacheCrypto(
                "cmc",
                createRate("cmc", "USD", "BTC", "0.000015"),
                createRate("cmc", "USD", "ETH", "0.00043"));
        cacheCrypto(
                "okx",
                createRate("okx", "USD", "BTC", "0.00002"));

        makeRequest("/api/rates/all")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.FIAT.mcc.length()").value(2))
                .andExpect(jsonPath("$.CRYPTO.cmc.length()").value(2))
                .andExpect(jsonPath("$.CRYPTO.okx.length()").value(1))
                .andExpect(jsonPath("$.FIAT.cmc").doesNotExist())
                .andExpect(jsonPath("$.CRYPTO.mcc").doesNotExist());
    }

    @Test
    void getAll_withEmptyCache_returnsEmptyGroups() throws Exception {
        makeRequest("/api/rates/all")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.FIAT").isEmpty())
                .andExpect(jsonPath("$.CRYPTO").isEmpty());
    }

    private ResultActions makeRequest(String uri) throws Exception {
        return mockMvc.perform(authenticated(get(uri)));
    }

    private CurrencyRate jsonRate(String uri) throws Exception {
        String json = makeRequest(uri)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readValue(json, CurrencyRate.class);
    }
}