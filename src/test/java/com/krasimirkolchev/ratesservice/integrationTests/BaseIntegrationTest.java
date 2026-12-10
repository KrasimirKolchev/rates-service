package com.krasimirkolchev.ratesservice.integrationTests;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.krasimirkolchev.ratesservice.cache.RatesCache;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.persistence.CryptoRatesPersistence;
import com.krasimirkolchev.ratesservice.persistence.CryptoRatesRepository;
import com.krasimirkolchev.ratesservice.persistence.FiatRatesPersistence;
import com.krasimirkolchev.ratesservice.persistence.FiatRatesRepository;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;


@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Tag("integration")
public abstract class BaseIntegrationTest {
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    static final MySQLContainer<?> mysql =
            new MySQLContainer<>("mysql:8.4")
                    .withDatabaseName("rates_test")
                    .withUsername("root")
                    .withPassword("password");

    static final GenericContainer<?> redis =
            new GenericContainer<>("redis:7-alpine")
                    .withExposedPorts(6379);

    static final WireMockServer wireMock = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());

    static {
        mysql.start();
        redis.start();
        wireMock.start();
    }


    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);

        registry.add("spring.flyway.url", mysql::getJdbcUrl);
        registry.add("spring.flyway.user", mysql::getUsername);
        registry.add("spring.flyway.password", mysql::getPassword);

        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));

        String wireMock = BaseIntegrationTest.wireMock.baseUrl();
        registry.add("moneyconvert.fiat.quote.endpoint", () -> wireMock + "/api/latest.json");
        registry.add("coinmarketcap.crypto.quote.endpoint", () -> wireMock + "/v2/cryptocurrency/quotes/latest");
        registry.add("coinmarketcap.crypto.map.endpoint", () -> wireMock + "/v2/cryptocurrency/map");
        registry.add("okx.market.tickers.endpoint", () -> wireMock + "/api/v5/market/index-tickers");
        registry.add("binance.demo.endpoint", () -> wireMock);
        registry.add("binance.demo.apiKey", () -> "test-api-key");
        registry.add("binance.demo.secretKey", () -> "test-secret-key");
    }

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected RatesCache ratesCache;
    @Autowired
    protected FiatRatesRepository fiatRatesRepository;
    @Autowired
    protected CryptoRatesRepository cryptoRatesRepository;
    @Autowired
    protected FiatRatesPersistence fiatRatesPersistence;
    @Autowired
    protected CryptoRatesPersistence cryptoRatesPersistence;
    @Autowired
    private RedisConnectionFactory redisConnectionFactory;
    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    protected void resetState() {
        wireMock.resetAll();

        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            connection.serverCommands().flushAll();
        }

        fiatRatesRepository.deleteAllInBatch();
        cryptoRatesRepository.deleteAllInBatch();

        circuitBreakerRegistry.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
    }

    protected void saveFiat(CurrencyRate... rates) {
        fiatRatesPersistence.replaceAll("mcc", List.of(rates));
    }

    protected void saveCrypto(String provider, CurrencyRate... rates) {
        cryptoRatesPersistence.replaceAll(provider, List.of(rates));
    }

    protected void cacheFiat(CurrencyRate... rates) {
        ratesCache.replaceAll("mcc", List.of(rates), CACHE_TTL, RateType.FIAT);
    }

    protected void cacheCrypto(String provider, CurrencyRate... rates) {
        ratesCache.replaceAll(provider, List.of(rates), CACHE_TTL, RateType.CRYPTO);
    }

    protected MockHttpServletRequestBuilder authenticated(MockHttpServletRequestBuilder request) {
        return request.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER")));
    }

}
