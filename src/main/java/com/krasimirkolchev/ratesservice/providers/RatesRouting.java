package com.krasimirkolchev.ratesservice.providers;

import com.krasimirkolchev.apicommon.dto.CryptoAsset;
import com.krasimirkolchev.apicommon.loader.CryptoAssetLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class RatesRouting {
    private final CryptoAssetLoader assetLoader;
    private final Set<String> fiatCodes;
    private final List<String> cryptoProviders;
    private final String fiatProvider;

    public RatesRouting(CryptoAssetLoader assetLoader,
                        @Value("${fiat.codes.iso-4217}") String fiat,
                        @Value("${rates.crypto.providers}") List<String> cryptoProviders,
                        @Value("${rates.fiat.provider}") String fiatProvider) {
        this.assetLoader = assetLoader;
        this.fiatCodes = toSet(fiat);
        this.cryptoProviders = cryptoProviders.stream().map(p -> p.trim().toLowerCase()).toList();
        this.fiatProvider = fiatProvider.trim().toLowerCase();
    }

    public boolean isCrypto(String c) {
        return assetLoader.getAllCryptoAssets().stream().map(CryptoAsset::symbol).toList().contains(c);
    }

    public boolean isFiat(String c) {
        return fiatCodes.contains(c);
    }

    public boolean isCryptoProvider(String p) {
        return cryptoProviders.contains(p);
    }

    public List<String> cryptoProviders() {
        return cryptoProviders;
    }

    public String fiatProvider() {
        return fiatProvider;
    }

    private static Set<String> toSet(String csv) {
        return Arrays.stream(csv.split(",")).map(String::trim)
                .map(String::toUpperCase).collect(Collectors.toSet());
    }
}
