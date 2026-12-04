package com.demo.cartactivity.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KafkaConfig {

    /**
     * Bad messages never reach here: the listener sends bad JSON and DB-rejected rows to the DLQ.
     * What reaches here is an infrastructure failure, e.g. the database is down: every message would fail, so retry the whole
     * batch every second until it works. Never skip, or cart activity is lost. Re-processing is safe
     * because old versions are ignored.
     */
    @Bean
    public DefaultErrorHandler errorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
    }

    /** The dead-letter topic is owned by this consumer, so it creates it. */
    @Bean
    public NewTopic deadLetterTopic(@Value("${app.dlq-topic}") String dlqTopic) {
        return TopicBuilder.name(dlqTopic).partitions(1).replicas(1).build();
    }
}
