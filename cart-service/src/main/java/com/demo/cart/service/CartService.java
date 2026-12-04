package com.demo.cart.service;

import com.demo.cart.dto.CartEvent;
import com.demo.cart.dto.EventType;
import com.demo.cart.entity.Cart;
import com.demo.cart.entity.CartOwner;
import com.demo.cart.entity.OutboxEvent;
import com.demo.cart.exception.CartNotFoundException;
import com.demo.cart.repository.CartRepository;
import com.demo.cart.repository.OutboxRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;

/**
 * Transactional outbox: every method updates the carts table AND inserts an outbox row
 * in ONE transaction. Both are saved, or neither is.
 */
@Service
public class CartService {

    private final CartRepository cartRepository;
    private final OutboxRepository outboxRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public CartService(CartRepository cartRepository, OutboxRepository outboxRepository, JsonMapper jsonMapper,
                       Clock clock) {
        this.cartRepository = cartRepository;
        this.outboxRepository = outboxRepository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Cart getCart(String cartId) {
        return findCart(cartId);
    }

    /** Creates the cart on the first add. */
    @Transactional
    public Cart addItem(String cartId, CartOwner owner) {
        Instant now = clock.instant();
        Cart cart = cartRepository.findById(cartId).orElseGet(() -> new Cart(cartId, owner, now));
        cart.changeItems(now);
        return saveWithEvent(cart, EventType.ITEM_ADDED);
    }

    @Transactional
    public Cart updateItem(String cartId) {
        Cart cart = findCart(cartId);
        cart.changeItems(clock.instant());
        return saveWithEvent(cart, EventType.ITEM_UPDATED);
    }

    @Transactional
    public Cart removeItem(String cartId) {
        Cart cart = findCart(cartId);
        cart.changeItems(clock.instant());
        return saveWithEvent(cart, EventType.ITEM_REMOVED);
    }

    @Transactional
    public Cart linkUser(String cartId, String userId) {
        Cart cart = findCart(cartId);
        cart.linkUser(userId, clock.instant());
        return saveWithEvent(cart, EventType.USER_LINKED);
    }

    @Transactional
    public Cart checkout(String cartId) {
        Cart cart = findCart(cartId);
        cart.checkout(clock.instant());
        return saveWithEvent(cart, EventType.CHECKED_OUT);
    }

    @Transactional
    public Cart clear(String cartId) {
        Cart cart = findCart(cartId);
        cart.clear(clock.instant());
        return saveWithEvent(cart, EventType.CLEARED);
    }

    private Cart findCart(String cartId) {
        return cartRepository.findById(cartId).orElseThrow(() -> new CartNotFoundException(cartId));
    }

    private Cart saveWithEvent(Cart cart, EventType type) {
        Cart saved = cartRepository.saveAndFlush(cart);     // flush so the new @Version is known
        String payload = jsonMapper.writeValueAsString(CartEvent.of(saved, type));
        outboxRepository.save(new OutboxEvent("cart", saved.getCartId(), type.name(), payload, clock.instant()));
        return saved;
    }
}
