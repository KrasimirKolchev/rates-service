package com.krasimirkolchev.ratesservice.dto.cmc;

import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@NoArgsConstructor
public class CryptoData {
    private List<Tag> tags;
    private Integer id;
    private String name;
    private String symbol;
    private String slug;
    private Byte is_active;
    private Boolean infinite_supply;
    private Byte is_fiat;
    private BigDecimal circulating_supply;
    private BigDecimal total_supply;
    private BigDecimal max_supply;
    private LocalDateTime date_added;
    private Integer num_market_pairs;
    private Integer cmc_rank;
    private LocalDateTime last_updated;
    private transient String platform;
    private Double self_reported_circulating_supply;
    private Double self_reported_market_cap;
    private List<Quote> quote;
}

