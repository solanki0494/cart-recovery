package com.demo.cartactivity.detector;

import com.demo.cartactivity.client.Policy;
import com.demo.cartactivity.client.PolicyClient;
import com.demo.cartactivity.dto.CartAbandonedEvent;
import com.demo.cartactivity.entity.AbandonmentTimer;
import com.demo.cartactivity.entity.CartActivity;
import com.demo.cartactivity.entity.OutboxEvent;
import com.demo.cartactivity.repository.AbandonmentTimerRepository;
import com.demo.cartactivity.repository.CartActivityRepository;
import com.demo.cartactivity.repository.OutboxRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AbandonmentService {

    static final int BATCH_SIZE = 500;

    private final AbandonmentTimerRepository timerRepository;
    private final CartActivityRepository cartRepository;
    private final OutboxRepository outboxRepository;
    private final PolicyClient policyClient;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AbandonmentService(AbandonmentTimerRepository timerRepository, CartActivityRepository cartRepository,
                              OutboxRepository outboxRepository, PolicyClient policyClient, JsonMapper jsonMapper,
                              Clock clock) {
        this.timerRepository = timerRepository;
        this.cartRepository = cartRepository;
        this.outboxRepository = outboxRepository;
        this.policyClient = policyClient;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /**
     * One transaction: take up to 500 due timers, look up their carts in one query, decide each, delete the timers.
     * Writing the outbox row and clearing the timer commit together: the event can't be lost or sent twice by us.
     * Returns how many timers were handled.
     */
    @Transactional
    public int processDueTimers(Instant cutoff) {
        List<AbandonmentTimer> due = timerRepository.claimDue(cutoff, BATCH_SIZE);
        if (due.isEmpty()) {
            return 0;
        }
        Policy policy = policyClient.current();
        Map<String, CartActivity> carts = cartRepository
                .findByCartIdInOrderByCartId(due.stream().map(AbandonmentTimer::getCartId).toList())
                .stream().collect(Collectors.toMap(CartActivity::getCartId, Function.identity()));

        List<AbandonmentTimer> reArmed = new ArrayList<>();
        List<OutboxEvent> abandoned = new ArrayList<>();
        for (AbandonmentTimer timer : due) {
            CartActivity cart = carts.get(timer.getCartId());
            Instant idleUntil = cart.getLastActiveAt().plus(policy.inactivityWindow());

            if (!cart.isActive()) {
                cart.timerDone();                                            // purchased or cleared: nothing to do
            } else if (idleUntil.isAfter(cutoff)) {
                reArmed.add(new AbandonmentTimer(cart.getCartId(), idleUntil)); // edited since: check again later
            } else {
                abandoned.add(outboxRow(cart, policy));                      // idle for the whole window
                cart.timerDone();
            }
        }
        timerRepository.deleteAll(due);
        timerRepository.saveAll(reArmed);
        outboxRepository.saveAll(abandoned);
        return due.size();
    }

    private OutboxEvent outboxRow(CartActivity cart, Policy policy) {
        Instant now = clock.instant();
        String payload = jsonMapper.writeValueAsString(CartAbandonedEvent.of(cart, now, policy.version()));
        return new OutboxEvent("cart-abandoned", cart.getCartId(), "CART_ABANDONED", payload, now);
    }
}
