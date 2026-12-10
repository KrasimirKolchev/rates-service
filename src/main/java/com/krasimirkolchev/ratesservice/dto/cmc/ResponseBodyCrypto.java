package com.krasimirkolchev.ratesservice.dto.cmc;

import lombok.*;

import java.util.List;

@Data
public class ResponseBodyCrypto {
    private ResponseStatus status;
    private List<CryptoData> data;
}
