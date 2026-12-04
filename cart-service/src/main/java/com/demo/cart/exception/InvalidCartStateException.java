package com.demo.cart.exception;

public class InvalidCartStateException extends RuntimeException {

    public InvalidCartStateException(String message) {
        super(message);
    }
}
