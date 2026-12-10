package com.krasimirkolchev.ratesservice.dto.okx;

import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Getter
@NoArgsConstructor
public class OKXMarketResponse {

    private String code;
    private String msg;
    private List<OKXTicker> data;
}
