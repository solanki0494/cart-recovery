package com.demo.reminder.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Reads the SOURCE OF TRUTH (cart-service, standing in for Cart + Order services), not our copy of it.
 * Returns null if the cart no longer exists. Throws if cart-service can't answer: the scheduler retries the job.
 */
@Component
public class CartClient {

    private final RestClient restClient;

    public CartClient(@Value("${app.cart-url}") String cartUrl) {
        this.restClient = Http.client(cartUrl);
    }

    public CartView get(String cartId) {
        return restClient.get().uri("/carts/{id}", cartId).exchange((request, response) -> {
            if (response.getStatusCode().value() == 404) {
                return null;
            }
            if (response.getStatusCode().isError()) {
                throw new IllegalStateException("cart-service answered " + response.getStatusCode());
            }
            return response.bodyTo(CartView.class);
        });
    }
}
