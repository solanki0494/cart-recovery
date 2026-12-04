package com.demo.cart.controller;

import com.demo.cart.entity.Cart;
import com.demo.cart.entity.CartOwner;
import com.demo.cart.service.CartService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/carts/{cartId}")
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public Cart getCart(@PathVariable String cartId) {
        return cartService.getCart(cartId);
    }

    /** Body: {"ownerType": "GUEST", "ownerId": "session-1"} or {"ownerType": "USER", "ownerId": "user-1"} */
    @PostMapping("/add-item")
    public Cart addItem(@PathVariable String cartId, @Valid @RequestBody CartOwner owner) {
        return cartService.addItem(cartId, owner);
    }

    @PostMapping("/update-item")
    public Cart updateItem(@PathVariable String cartId) {
        return cartService.updateItem(cartId);
    }

    @PostMapping("/remove-item")
    public Cart removeItem(@PathVariable String cartId) {
        return cartService.removeItem(cartId);
    }

    @PostMapping("/link-user/{userId}")
    public Cart linkUser(@PathVariable String cartId, @PathVariable String userId) {
        return cartService.linkUser(cartId, userId);
    }

    @PostMapping("/checkout")
    public Cart checkout(@PathVariable String cartId) {
        return cartService.checkout(cartId);
    }

    @PostMapping("/clear")
    public Cart clear(@PathVariable String cartId) {
        return cartService.clear(cartId);
    }
}
