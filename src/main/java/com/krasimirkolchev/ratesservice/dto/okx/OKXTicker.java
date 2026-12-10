package com.krasimirkolchev.ratesservice.dto.okx;

import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Getter
@NoArgsConstructor
public class OKXTicker {
        private String instId;
        private Double idxPx;
        private Double high24h;
        private Double sodUtc0;
        private Double open24h;
        private Double low24h;
        private Double sodUtc8;
        private Long ts;
}
