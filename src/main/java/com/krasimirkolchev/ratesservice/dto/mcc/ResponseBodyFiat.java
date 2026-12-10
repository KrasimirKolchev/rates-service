package com.krasimirkolchev.ratesservice.dto.mcc;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

@Data
public class ResponseBodyFiat {
    private String base;
    private String disclaimer;
    private String license;
    private Map<String, Double> rates;
    private String source;
    private LocalDateTime ts;
}
