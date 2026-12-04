package com.demo.reminder.scheduler;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DeadJobRepository extends JpaRepository<DeadJob, UUID> {
}
