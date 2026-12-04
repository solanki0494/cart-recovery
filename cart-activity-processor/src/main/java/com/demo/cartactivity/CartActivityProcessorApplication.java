package com.demo.cartactivity;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import com.demo.cartactivity.config.FakeClock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.nio.file.Path;
import java.time.Clock;

@SpringBootApplication
@EnableScheduling
public class CartActivityProcessorApplication {

    public static void main(String[] args) {
        SpringApplication.run(CartActivityProcessorApplication.class, args);
    }

    /** All "now" comes from here, so a fake clock can move time forward in tests. */
    @Bean
    public Clock clock(@Value("${app.fake-clock-file:}") String fakeClockFile) {
        return fakeClockFile.isBlank() ? Clock.systemUTC() : new FakeClock(Path.of(fakeClockFile));
    }
}
