package com.demo.cartactivity.service;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Sends a message that can never be processed to the dead-letter topic, unchanged, with headers saying
 * why it failed and where it came from. Someone can inspect it, fix it and re-publish it later.
 */
@Service
public class DeadLetterPublisher {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterPublisher.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String dlqTopic;

    public DeadLetterPublisher(KafkaTemplate<String, String> kafkaTemplate, @Value("${app.dlq-topic}") String dlqTopic) {
        this.kafkaTemplate = kafkaTemplate;
        this.dlqTopic = dlqTopic;
    }

    public void send(ConsumerRecord<String, String> failed, String reason) {
        ProducerRecord<String, String> dlqRecord = new ProducerRecord<>(dlqTopic, failed.key(), failed.value());
        dlqRecord.headers()
                .add("dlq-reason", reason.getBytes(UTF_8))
                .add("original-topic", failed.topic().getBytes(UTF_8))
                .add("original-partition", String.valueOf(failed.partition()).getBytes(UTF_8))
                .add("original-offset", String.valueOf(failed.offset()).getBytes(UTF_8));

        // Wait for Kafka to confirm: the batch offset must not be committed before the DLQ has the message.
        kafkaTemplate.send(dlqRecord).join();
        log.warn("sent {}-{}@{} to {}: {}", failed.topic(), failed.partition(), failed.offset(), dlqTopic, reason);
    }
}
