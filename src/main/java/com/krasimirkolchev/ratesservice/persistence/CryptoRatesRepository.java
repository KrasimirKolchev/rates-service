package com.krasimirkolchev.ratesservice.persistence;

import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CryptoRatesRepository extends JpaRepository<CryptoRatesModel, Long> {

    @Modifying
    @Query("""
                UPDATE CryptoRatesModel c
                SET c.currencyState = 'INACTIVE'
                WHERE c.currencyState = 'ACTIVE'
                AND c.provider = :provider
            """)
    void deactivateActiveRates(String provider);

    Optional<CryptoRatesModel> findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
            String provider, String base, String quote, CurrencyState state);
}
