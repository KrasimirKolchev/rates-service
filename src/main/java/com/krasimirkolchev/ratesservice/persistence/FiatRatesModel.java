package com.krasimirkolchev.ratesservice.persistence;

import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "fiat_rates")
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode
public class FiatRatesModel implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "provider")
    private String provider;
    @Column(name = "base")
    private String base;
    @Column(name = "quote")
    private String quote;
    @Column(precision = 19, scale = 8)
    private BigDecimal price;
    @Column(name = "updated_at")
    private Instant updatedAt;
    @Enumerated(EnumType.STRING)
    private CurrencyState currencyState;

    public FiatRatesModel(
            String provider,
            String base,
            String quote,
            BigDecimal price,
            Instant updatedAt,
            CurrencyState currencyState) {
        this.provider = provider;
        this.base = base;
        this.quote = quote;
        this.price = price;
        this.updatedAt = updatedAt;
        this.currencyState = currencyState;
    }
}
