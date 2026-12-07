package com.demo.reminder.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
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
     * A message that can't be parsed or misses a required field (NullPointerException) goes straight to the DLQ:
     * retrying can't fix it. The topic is named explicitly, because the library's default is "<topic>-dlt".
     * Anything else (DB down, experiment-engine down ...) is retried every second until it works
     * (for experiment-engine: at most 5 minutes, see ExperimentClient).
     */
    @Bean
    public DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DefaultErrorHandler handler = new DefaultErrorHandler(
                new DeadLetterPublishingRecoverer(kafkaTemplate,
                        (record, error) -> new TopicPartition(record.topic() + ".DLT", record.partition())),
                new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(JacksonException.class, NullPointerException.class);
        return handler;
    }

    /** Same partition count as the original topics: the recoverer keeps the partition number. */
    @Bean
    public NewTopic abandonedDeadLetterTopic(@Value("${app.topic}") String topic) {
        return new NewTopic(topic + ".DLT", 24, (short) 1);
    }

    @Bean
    public NewTopic sendDeadLetterTopic(@Value("${app.send-topic}") String topic) {
        return new NewTopic(topic + ".DLT", 24, (short) 1);
    }
}
