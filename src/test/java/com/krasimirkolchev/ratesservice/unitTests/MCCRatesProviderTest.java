package com.krasimirkolchev.ratesservice.unitTests;

import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.exception.RatesProviderUnavailableException;
import com.krasimirkolchev.ratesservice.providers.MCCRatesProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MCCRatesProviderTest {
    private static final String ENDPOINT = "https://example.com/rates";
    @Mock
    private RestClient restClient;
    private MCCRatesProvider ratesProvider;

    @BeforeEach
    void setUp() {
        ratesProvider = new MCCRatesProvider(restClient);
        ReflectionTestUtils.setField(ratesProvider, "fiatRatesEndpoint", ENDPOINT);
        ReflectionTestUtils.setField(ratesProvider, "fiatCodesIso", "USD,GBP,EUR");
    }

    @Test
    void fetchRates_shouldMapProviderResponseToCurrencyRates() {
        String response = """
                {
                  "base": "USD",
                  "rates": {
                    "EUR": 1.17,
                    "GBP": 0.86
                  },
                  "ts": "2026-08-13T07:00:00Z"
                }
                """;

        mockResponse(response);

        List<CurrencyRate> result = ratesProvider.fetchRates();

        assertThat(result).hasSize(2);
        assertThat(result).extracting(CurrencyRate::getBase).containsOnly("USD");
        assertThat(result).extracting(CurrencyRate::getQuote).containsExactlyInAnyOrder("EUR", "GBP");
        assertThat(result).extracting(CurrencyRate::getRate)
                .containsExactlyInAnyOrder(new BigDecimal("1.17"), new BigDecimal("0.86"));

        assertThat(result).allSatisfy(rate ->
                        assertThat(rate.getRateStatus()).isEqualTo(RateStatus.FRESH));

        assertThat(result).allSatisfy(rate ->
                        assertThat(rate.getTimestamp()).isEqualTo(Instant.parse("2026-08-13T07:00:00Z")));

        verify(restClient).get();
    }

    @Test
    void fetchRates_shouldIgnoreCurrenciesNotConfiguredAsFiat() {
        String response = """
                {
                  "base": "USD",
                  "rates": {
                    "EUR": 1.17,
                    "GBP": 0.86,
                    "BTC": 0.00001,
                    "ETH": 0.0003
                  },
                  "ts": "2026-08-13T07:00:00Z"
                }
                """;

        mockResponse(response);

        List<CurrencyRate> result = ratesProvider.fetchRates();

        assertThat(result).extracting(CurrencyRate::getQuote).containsExactlyInAnyOrder("EUR", "GBP");

        assertThat(result).noneMatch(rate ->
                        rate.getQuote().equals("BTC") || rate.getQuote().equals("ETH"));
    }

    @Test
    void fetchRates_shouldConvertProviderTimestampToInstant() {
        String response = """
                {
                  "base": "USD",
                  "rates": {
                    "EUR": 1.17
                  },
                  "ts": "2026-08-13T07:30:45Z"
                }
                """;

        mockResponse(response);

        List<CurrencyRate> result = ratesProvider.fetchRates();

        assertThat(result.get(0).getTimestamp()).isEqualTo(Instant.parse("2026-08-13T07:30:45Z"));
    }

    @Test
    void fetchRates_shouldThrowException_whenRatesAreEmpty() {
        String response = """
                {
                  "base": "USD",
                  "rates": {},
                  "ts": "2026-08-13T07:00:00Z"
                }
                """;

        mockResponse(response);

        assertThatThrownBy(() -> ratesProvider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("Money Convert unavailable");
    }

    @Test
    void fetchRates_shouldThrowException_whenProviderResponseIsNull() {
        mockResponse("null");

        assertThatThrownBy(() -> ratesProvider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("Money Convert unavailable");
    }

    @Test
    void fetchRates_shouldThrowException_whenRatesFieldIsMissing() {
        mockResponse("""
            {"base":"USD","ts":"2026-08-13T07:00:00Z"}""");

        assertThatThrownBy(() -> ratesProvider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("Money Convert unavailable");
    }

    @Test
    void fallback_shouldThrowProviderUnavailableExceptionWithOriginalCause() {
        RuntimeException cause = new RuntimeException("Connection failed");

        assertThatThrownBy(() -> ratesProvider.fallback(cause))
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("Fiat rates provider unavailable")
                .hasCause(cause);
    }

    private void mockResponse(String response) {
        RestClient.RequestHeadersUriSpec request = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);

        when(restClient.get()).thenReturn(request);
        when(request.uri(ENDPOINT)).thenReturn(request);
        when(request.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(String.class)).thenReturn(response);
    }
}