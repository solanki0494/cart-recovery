package com.demo.cart.exception;

public class CartNotFoundException extends RuntimeException {

    public CartNotFoundException(String cartId) {
        super("cart " + cartId + " not found");
    }
}
