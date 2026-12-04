package com.demo.cart;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import com.demo.cart.config.FakeClock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.nio.file.Path;
import java.time.Clock;

@SpringBootApplication
@EnableScheduling
public class CartServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CartServiceApplication.class, args);
    }

    /** All code reads time from this bean, so tests can replace it with a fixed or fake clock. */
    @Bean
    public Clock clock(@Value("${app.fake-clock-file:}") String fakeClockFile) {
        return fakeClockFile.isBlank() ? Clock.systemUTC() : new FakeClock(Path.of(fakeClockFile));
    }
}
