package com.demo.reminder.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.core.JacksonException;

@Configuration
public class KafkaConfig {

    /**
     * A message that can't be parsed goes straight to the DLQ (retrying can't fix it).
     * Anything else (DB down, experiment-engine down ...) is retried every second until it works
     * (for experiment-engine: at most 5 minutes, see ExperimentClient).
     */
    @Bean
    public DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DefaultErrorHandler handler = new DefaultErrorHandler(
                new DeadLetterPublishingRecoverer(kafkaTemplate),
                new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(JacksonException.class);
        return handler;
    }

    /** Same partition count as cart-abandoned: the recoverer keeps the original partition number. */
    @Bean
    public NewTopic deadLetterTopic(@Value("${app.dlq-topic}") String name) {
        return new NewTopic(name, 24, (short) 1);
    }
}
