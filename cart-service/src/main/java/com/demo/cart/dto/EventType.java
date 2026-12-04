package com.demo.cart.dto;

public enum EventType {
    ITEM_ADDED,
    ITEM_UPDATED,
    ITEM_REMOVED,
    USER_LINKED,     // guest logged in, cart now belongs to the user
    CHECKED_OUT,
    CLEARED
}
