package com.demo.policy.repository;

import com.demo.policy.entity.Policy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PolicyRepository extends JpaRepository<Policy, Integer> {

    /** The current policy = the highest version. */
    Optional<Policy> findTopByOrderByVersionDesc();
}
