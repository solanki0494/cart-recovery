package com.demo.reminder.repository;

import com.demo.reminder.entity.Journey;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface JourneyRepository extends JpaRepository<Journey, String> {

    /** SELECT ... FOR UPDATE: a new CartAbandoned and a firing reminder never change one journey at the same time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Journey> findByCartId(String cartId);
}
