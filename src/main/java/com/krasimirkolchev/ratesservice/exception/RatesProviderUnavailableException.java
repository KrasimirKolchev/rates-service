package com.krasimirkolchev.ratesservice.exception;

public class RatesProviderUnavailableException extends RuntimeException {

    public RatesProviderUnavailableException(String message) {
        super(message);
    }

    public RatesProviderUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
