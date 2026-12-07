package com.demo.verifier;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.*;

/**
 * Watches the pipeline's two outputs, starting from "now" (older messages are ignored):
 *   cart-abandoned -> "P1 v0"        (which carts were detected, and for which idle period)
 *   reminder-send  -> "P1 reminder 1" (which reminders actually fired)
 * Only carts of the current run (id prefix) are recorded. Lists, not sets: a reminder fired twice must show up twice.
 */
@Component
public class TopicRecorder implements AutoCloseable {

    private static final String ABANDONED = "cart-abandoned";
    private static final String SENT = "reminder-send";

    private final KafkaConsumer<String, String> consumer;
    private final JsonMapper jsonMapper;
    private final List<String> abandoned = new ArrayList<>();
    private final List<String> sent = new ArrayList<>();
    private String runPrefix;

    public TopicRecorder(@Value("${app.kafka}") String bootstrapServers, JsonMapper jsonMapper) {
        this.consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false));
        this.jsonMapper = jsonMapper;
    }

    /** Start listening at the current end of both topics. */
    public void start(String runPrefix) {
        this.runPrefix = runPrefix;
        List<TopicPartition> partitions = consumer.partitionsFor(ABANDONED)
                .stream()
                .map(p -> new TopicPartition(p.topic(), p.partition())).toList();

        List<TopicPartition> all = new ArrayList<>(partitions);
        consumer.partitionsFor(SENT).forEach(p -> all.add(new TopicPartition(p.topic(), p.partition())));
        consumer.assign(all);
        consumer.seekToEnd(all);
        all.forEach(consumer::position);      // resolve the end offsets now, before anything happens
    }

    /** Read whatever arrived in the next ~second. */
    public void poll() {
        for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofSeconds(1))) {
            JsonNode event = jsonMapper.readTree(record.value());
            String cartId = event.get("cartId").asString();
            if (!cartId.startsWith(runPrefix)) {
                continue;
            }
            String cart = cartId.substring(runPrefix.length());
            if (record.topic().equals(ABANDONED)) {
                abandoned.add(cart + " v" + event.get("cartVersion").asLong());
            } else {
                sent.add(cart + " reminder " + event.get("stage").asInt());
            }
        }
    }

    public List<String> abandoned() { return abandoned.stream().sorted().toList(); }
    public List<String> sent() { return sent.stream().sorted().toList(); }

    @Override
    public void close() {
        consumer.close();
    }
}
