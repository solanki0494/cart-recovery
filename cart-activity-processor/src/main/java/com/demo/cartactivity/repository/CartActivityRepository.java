package com.demo.cartactivity.repository;

import com.demo.cartactivity.entity.CartActivity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Collection;
import java.util.List;

public interface CartActivityRepository extends JpaRepository<CartActivity, String> {

    /**
     * Loads and row-locks the carts (SELECT ... FOR UPDATE), sorted to avoid deadlocks.
     * Both the listener and the detector use it, so they never both change one cart at the same time.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<CartActivity> findByCartIdInOrderByCartId(Collection<String> cartIds);
}
