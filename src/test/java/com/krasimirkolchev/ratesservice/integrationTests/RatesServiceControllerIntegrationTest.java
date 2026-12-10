package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.apicommon.dto.BatchConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionRequest;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RatesServiceControllerIntegrationTest extends BaseIntegrationTest {

    @BeforeEach
    void setUp() {
        saveFiat(createRate("mcc", "USD", "GBP", "0.86"),
                createRate("mcc", "USD", "EUR", "0.92"));

    }

    @Test
    void convert_shouldReturn200_forValidConversion() throws Exception {
        ConversionRequest request =
                new ConversionRequest("USD", "GBP", new BigDecimal("100"));

        mockMvc.perform(authenticated(post("/api/rates/convert", "mcc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fromCurrency").value("USD"))
                .andExpect(jsonPath("$.toCurrency").value("GBP"))
                .andExpect(jsonPath("$.inputAmount").value(100))
                .andExpect(jsonPath("$.outputRate").value(0.86))
                .andExpect(jsonPath("$.outputAmount").value(86.00))
                .andExpect(jsonPath("$.rateStatus").value("FRESH"))
                .andExpect(jsonPath("$.provider").value("mcc"));
    }

    @Test
    void convert_shouldReturn400_forInvalidRequest() throws Exception {
        String request = """
                {
                    "fromCurrency": "",
                    "toCurrency": "GBP",
                    "amount": 100
                }
                """;

        mockMvc.perform(authenticated(post("/api/rates/convert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Failed"))
                .andExpect(jsonPath("$.errors.fromCurrency").value("From Currency is required"));
    }

    @Test
    void convert_shouldReturn400_forMissingRequestBody() throws Exception {
        mockMvc.perform(authenticated(post("/api/rates/convert")
                        .contentType(MediaType.APPLICATION_JSON)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Malformed Request"))
                .andExpect(jsonPath("$.detail").value("Request body is missing or invalid"));
    }

    @Test
    void convert_shouldReturn400_forMalformedJson() throws Exception {
        mockMvc.perform(authenticated(post("/api/rates/convert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "fromCurrency": "USD",
                                    "toCurrency": "GBP",
                                    "amount":
                                }
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Malformed Request"))
                .andExpect(jsonPath("$.detail").value("Request body is missing or invalid"));
    }

    @Test
    void convert_shouldReturn404_whenRateIsNotFound() throws Exception {
        ConversionRequest request =
                new ConversionRequest("USD", "CZK", new BigDecimal("100"));

        mockMvc.perform(authenticated(post("/api/rates/convert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Rate Not Found"))
                .andExpect(jsonPath("$.detail").value(containsString("CZK")));
    }

    @Test
    void convert_shouldReturnStaleRate_whenCachedRateIsStale() throws Exception {
        CurrencyRate rate = createRate(
                "mcc",
                "USD",
                "EUR",
                "1.17",
                Instant.now().minusSeconds(1200)
        );

        ratesCache.replaceAll("mcc", List.of(rate), Duration.ofMinutes(1), RateType.FIAT);

        ConversionRequest request =
                new ConversionRequest("USD", "EUR", new BigDecimal("100"));

        mockMvc.perform(authenticated(post("/api/rates/convert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fromCurrency").value("USD"))
                .andExpect(jsonPath("$.toCurrency").value("EUR"))
                .andExpect(jsonPath("$.inputAmount").value(100))
                .andExpect(jsonPath("$.outputRate").value(1.17))
                .andExpect(jsonPath("$.outputAmount").value(117.00))
                .andExpect(jsonPath("$.rateStatus").value("STALE"));
    }

    @Test
    void convert_shouldReturn404_forInvalidCurrency() throws Exception {
        createRate("mcc", "USD", "GBP", "0.86");
        ConversionRequest request =
                new ConversionRequest("GBP", "INVALID", new BigDecimal("100"));

        mockMvc.perform(authenticated(post("/api/rates/convert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Rate Not Found"))
                .andExpect(jsonPath("$.detail")
                        .value("Unsupported currency: INVALID"));
    }

    @Test
    void batchConvert_shouldReturn200_forMultipleSuccessfulConversions() throws Exception {
        createRate("mcc", "USD", "GBP", "0.86");
        createRate("mcc", "USD", "EUR", "0.92");

        BatchConversionRequest requests = new BatchConversionRequest(List.of(
                new ConversionRequest("USD", "GBP", new BigDecimal("100")),
                new ConversionRequest("USD", "EUR", new BigDecimal("200"))
        ));

        mockMvc.perform(authenticated(post("/api/rates/batchConvert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requests))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))

                .andExpect(jsonPath("$[0].fromCurrency").value("USD"))
                .andExpect(jsonPath("$[0].toCurrency").value("GBP"))
                .andExpect(jsonPath("$[0].inputAmount").value(100))
                .andExpect(jsonPath("$[0].outputRate").value(0.86))
                .andExpect(jsonPath("$[0].outputAmount").value(86.00))
                .andExpect(jsonPath("$[0].rateStatus").value("FRESH"))

                .andExpect(jsonPath("$[1].fromCurrency").value("USD"))
                .andExpect(jsonPath("$[1].toCurrency").value("EUR"))
                .andExpect(jsonPath("$[1].inputAmount").value(200))
                .andExpect(jsonPath("$[1].outputRate").value(0.92))
                .andExpect(jsonPath("$[1].outputAmount").value(184.00))
                .andExpect(jsonPath("$[1].rateStatus").value("FRESH"));
    }

    @Test
    void batchConvert_shouldReturn400_whenRequestContainsInvalidConversion() throws Exception {
        createRate("mcc", "USD", "GBP", "0.86");
        createRate("mcc", "USD", "EUR", "0.91");
        BatchConversionRequest requests = new BatchConversionRequest(List.of(
                new ConversionRequest("USD", "GBP", new BigDecimal("100")),
                new ConversionRequest("", "EUR", new BigDecimal("200"))
        ));

        mockMvc.perform(authenticated(post("/api/rates/batchConvert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requests))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Failed"))
                .andExpect(jsonPath("$.errors.['conversionRequests[1].fromCurrency']")
                        .value("From Currency is required"));
    }

    @Test
    void batchConvert_shouldReturn400_whenRequestListIsEmpty() throws Exception {
        mockMvc.perform(authenticated(post("/api/rates/batchConvert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Malformed Request"));
    }

    @Test
    void batchConvert_shouldReturnStaleRate_whenCachedRateIsStale() throws Exception {
        CurrencyRate usdEurRate = createRate(
                "mcc",
                "USD",
                "EUR",
                "1.17",
                Instant.now().minusSeconds(1200)
        );

        CurrencyRate usdGbpRate = createRate(
                "mcc",
                "USD",
                "GBP",
                "0.86",
                Instant.now().minusSeconds(1200)
        );

        ratesCache.replaceAll("mcc", List.of(usdEurRate, usdGbpRate), Duration.ofMinutes(1), RateType.FIAT);

        BatchConversionRequest requests = new BatchConversionRequest(List.of(
                new ConversionRequest("USD", "EUR", new BigDecimal("100")),
                new ConversionRequest("USD", "GBP", new BigDecimal("200"))
        ));

        mockMvc.perform(authenticated(post("/api/rates/batchConvert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requests))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))

                .andExpect(jsonPath("$[0].fromCurrency").value("USD"))
                .andExpect(jsonPath("$[0].toCurrency").value("EUR"))
                .andExpect(jsonPath("$[0].inputAmount").value(100))
                .andExpect(jsonPath("$[0].outputRate").value(1.17))
                .andExpect(jsonPath("$[0].outputAmount").value(117.00))
                .andExpect(jsonPath("$[0].rateStatus").value("STALE"))

                .andExpect(jsonPath("$[1].fromCurrency").value("USD"))
                .andExpect(jsonPath("$[1].toCurrency").value("GBP"))
                .andExpect(jsonPath("$[1].inputAmount").value(200))
                .andExpect(jsonPath("$[1].outputRate").value(0.86))
                .andExpect(jsonPath("$[1].outputAmount").value(172.00))
                .andExpect(jsonPath("$[1].rateStatus").value("STALE"));
    }

    @Test
    void batchConvert_shouldReturn404_whenRateIsNotFound() throws Exception {
        BatchConversionRequest requests = new BatchConversionRequest(List.of(
                new ConversionRequest("USD", "GBP", new BigDecimal("100")),
                new ConversionRequest("GBP", "JPY", new BigDecimal("200"))
        ));

        createRate("mcc", "USD", "GBP", "0.86");

        mockMvc.perform(authenticated(post("/api/rates/batchConvert")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requests))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Rate Not Found"))
                .andExpect(jsonPath("$.detail")
                        .value("Unsupported currency: JPY"));
    }
}