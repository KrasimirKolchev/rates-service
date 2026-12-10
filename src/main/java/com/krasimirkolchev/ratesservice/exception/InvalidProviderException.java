package com.krasimirkolchev.ratesservice.exception;

public class InvalidProviderException extends RuntimeException {
    public InvalidProviderException(String message) {
        super(message);
    }
}
