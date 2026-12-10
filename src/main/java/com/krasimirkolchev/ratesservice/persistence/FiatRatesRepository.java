package com.krasimirkolchev.ratesservice.persistence;

import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface FiatRatesRepository extends JpaRepository<FiatRatesModel, Long> {

    @Modifying
    @Query("""
                UPDATE FiatRatesModel c
                SET c.currencyState = 'INACTIVE'
                WHERE c.currencyState = 'ACTIVE'
                AND c.provider = :provider
            """)
    void deactivateActiveRates(@Param("provider") String provider);

    Optional<FiatRatesModel> findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
            String provider, String base, String quote, CurrencyState state);
}
