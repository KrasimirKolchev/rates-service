package com.krasimirkolchev.ratesservice.cache;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.*;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class RedisRatesCache implements RatesCache {
    private static final String LIVE_RATES_KEY = "pricing:live:%s:%s:%s";
    private static final String SNAPSHOT_KEY = "pricing:snapshot:";
    private static final String TMP_SUFFIX = ":tmp";
    private final RedisTemplate<String, CurrencyRate> redisTemplate;

    @Autowired
    public RedisRatesCache(RedisTemplate<String, CurrencyRate> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Optional<CurrencyRate> get(String provider, String base, String quote) {
        log.info("Get rate from cache provider:{}, base:{}, quote:{}", provider, base, quote);
        return Optional.ofNullable(
                redisTemplate.opsForValue().get(buildLiveKey(provider, base, quote)));
    }

    @Override
    public void put(String provider, CurrencyRate rate, Duration ttl) {
        String liveKey = buildLiveKey(provider, rate.getBase(), rate.getQuote());

        redisTemplate.opsForValue().set(liveKey, rate, ttl);
    }

    @Override
    public void replaceAll(String provider, List<CurrencyRate> rates, Duration ttl, RateType rateType) {
        if (rates == null || rates.isEmpty()) {
            return;
        }

        String snapshotKey = getSnapshotKey(provider, rateType);
        String tempKey = snapshotKey + TMP_SUFFIX;

        Map<String, CurrencyRate> snapshot = rates.stream()
                .collect(Collectors.toMap(
                        rate -> buildSnapshotField(rate.getBase(), rate.getQuote()),
                        rate -> rate,
                        (first, second) -> second));

        redisTemplate.execute(new SessionCallback<List<Object>>() {
            @Override
            @SuppressWarnings("unchecked")
            public <K, V> List<Object> execute(RedisOperations<K, V> operations) {
                RedisOperations<String, CurrencyRate> ops = (RedisOperations<String, CurrencyRate>) operations;
                ops.multi();
                ops.delete(tempKey);
                ops.opsForHash().putAll(tempKey, snapshot);
                ops.expire(tempKey, ttl);
                ops.rename(tempKey, snapshotKey);
                snapshot.values().forEach(e ->
                        ops.opsForValue().set(buildLiveKey(provider, e.getBase(), e.getQuote()), e, ttl));
                return ops.exec();
            }
        });
    }

    @Override
    public Map<RateType, Map<String, List<CurrencyRate>>> getAllRates() {
        Map<RateType, Map<String, List<CurrencyRate>>> result =
                new EnumMap<>(RateType.class);

        for (RateType type : RateType.values()) {

            Map<String, List<CurrencyRate>> providers = new TreeMap<>();
            for (String provider : findProviders(type)) {
                List<CurrencyRate> rates = getSnapshot(provider, type);
                if (!rates.isEmpty()) {
                    providers.put(provider, rates);
                }
            }
            result.put(type, providers);
        }
        return result;
    }

    private List<String> findProviders(RateType type) {
        String pattern = SNAPSHOT_KEY + type.name().toLowerCase() + ":*";
        ScanOptions options = ScanOptions.scanOptions().match(pattern).count(100).build();

        List<String> providers = new ArrayList<>();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            while (cursor.hasNext()) {
                String key = cursor.next();
                if (!key.endsWith(TMP_SUFFIX)) {
                    providers.add(key.substring(key.lastIndexOf(':') + 1));
                }
            }
        }
        return providers;
    }

    private String extractProvider(String key) {
        return key.substring(key.lastIndexOf(':') + 1);
    }

    private String buildLiveKey(String provider, String base, String quote) {
        return LIVE_RATES_KEY.formatted(provider.toLowerCase(), base.toUpperCase(), quote.toUpperCase());
    }

    private String buildSnapshotField(String base, String quote) {
        return base.toUpperCase() + ":" + quote.toUpperCase();
    }

    private List<CurrencyRate> getSnapshot(String provider, RateType type) {
        String snapshotKey = getSnapshotKey(provider, type);

        return redisTemplate.opsForHash()
                .values(snapshotKey)
                .stream()
                .map(CurrencyRate.class::cast)
                .sorted(Comparator.comparing(CurrencyRate::getQuote))
                .toList();
    }

    private String getSnapshotKey(String provider, RateType type) {
        return SNAPSHOT_KEY + type.name().toLowerCase() + ":" + provider.toLowerCase();
    }
}
