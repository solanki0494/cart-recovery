package com.demo.cartactivity.service;

import com.demo.cartactivity.client.PolicyClient;
import com.demo.cartactivity.dto.CartEvent;
import com.demo.cartactivity.entity.AbandonmentTimer;
import com.demo.cartactivity.entity.CartActivity;
import com.demo.cartactivity.repository.AbandonmentTimerRepository;
import com.demo.cartactivity.repository.CartActivityRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CartActivityService {

    private final CartActivityRepository repository;
    private final AbandonmentTimerRepository timerRepository;
    private final PolicyClient policyClient;
    private final Clock clock;

    public CartActivityService(CartActivityRepository repository, AbandonmentTimerRepository timerRepository,
                               PolicyClient policyClient, Clock clock) {
        this.repository = repository;
        this.timerRepository = timerRepository;
        this.policyClient = policyClient;
        this.clock = clock;
    }

    /**
     * One transaction for the whole batch. Expects at most one event per cart.
     * A cart that becomes ACTIVE with no pending timer gets one, in the same transaction (new idle period).
     */
    @Transactional
    public void applyAll(Collection<CartEvent> events) {
        Duration window = policyClient.current().inactivityWindow();
        Instant now = clock.instant();
        List<String> cartIds = events.stream().map(CartEvent::cartId).toList();
        Map<String, CartActivity> existing = repository.findByCartIdInOrderByCartId(cartIds).stream()  // ONE locked query
                .collect(Collectors.toMap(CartActivity::getCartId, Function.identity()));

        List<CartActivity> newCarts = new ArrayList<>();
        List<AbandonmentTimer> newTimers = new ArrayList<>();
        for (CartEvent event : events) {
            CartActivity cart = existing.get(event.cartId());
            if (cart == null) {
                cart = new CartActivity(event);                       // first event for this cart
                newCarts.add(cart);
            } else if (event.version() > cart.getVersion()) {
                cart.update(event);                                   // batched UPDATE when the transaction commits
            } else {
                continue;                                             // duplicate or older event, ignore
            }
            if (cart.needsTimer()) {
                cart.timerArmed();
                newTimers.add(new AbandonmentTimer(cart.getCartId(), dueAt(cart, window, now)));
            }
        }
        repository.saveAll(newCarts);                                 // batched INSERT
        timerRepository.saveAll(newTimers);
    }

    /** End of the idle window; if that is already past (e.g. replaying old events), check now. */
    private static Instant dueAt(CartActivity cart, Duration window, Instant now) {
        Instant idleUntil = cart.getLastActiveAt().plus(window);
        return idleUntil.isBefore(now) ? now : idleUntil;
    }
}
