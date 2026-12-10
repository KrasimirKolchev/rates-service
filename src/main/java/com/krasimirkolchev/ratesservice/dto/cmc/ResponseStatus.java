package com.krasimirkolchev.ratesservice.dto.cmc;

import lombok.*;

import java.time.LocalDateTime;

@Data
public class ResponseStatus {
    private LocalDateTime timestamp;
    private Integer error_code;
    private String error_message;
    private Integer elapsed;
    private Integer creditCount;
}
