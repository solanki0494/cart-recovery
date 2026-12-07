package com.demo.verifier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/** What a shopper does (cart-service) and the policy under test (policy-configuration). */
@Component
public class CartApi {

    private final RestClient carts;
    private final RestClient policy;

    public CartApi(@Value("${app.cart-url}") String cartUrl, @Value("${app.policy-url}") String policyUrl) {
        this.carts = RestClient.create(cartUrl);
        this.policy = RestClient.create(policyUrl);
    }

    public void addItem(String cartId, String ownerType, String ownerId) {
        carts.post().uri("/carts/{id}/add-item", cartId).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("ownerType", ownerType, "ownerId", ownerId)).retrieve().toBodilessEntity();
    }

    public void editItem(String cartId) {
        carts.post().uri("/carts/{id}/update-item", cartId).retrieve().toBodilessEntity();
    }

    public void checkout(String cartId) {
        carts.post().uri("/carts/{id}/checkout", cartId).retrieve().toBodilessEntity();
    }

    /** The brief's defaults: abandoned after 30 min; reminders at 30 min, 1 h, 24 h after the last activity. */
    public void useDefaultPolicy() {
        policy.put().uri("/policy").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("inactivityWindow", "PT30M", "reminderOffsets", List.of("PT30M", "PT1H", "PT24H"),
                        "remindersEnabled", true))
                .retrieve().toBodilessEntity();
    }
}
