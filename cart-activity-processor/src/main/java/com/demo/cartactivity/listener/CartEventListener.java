package com.demo.cartactivity.listener;

import com.demo.cartactivity.detector.IngestMonitor;
import com.demo.cartactivity.dto.CartEvent;
import com.demo.cartactivity.service.CartActivityService;
import com.demo.cartactivity.service.DeadLetterPublisher;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class CartEventListener {

    /** A parsed event plus the Kafka record it came from (needed to send it to the DLQ). */
    private record Message(ConsumerRecord<String, String> record, CartEvent event) {
    }

    private final CartActivityService cartActivityService;
    private final DeadLetterPublisher deadLetterPublisher;
    private final JsonMapper jsonMapper;
    private final IngestMonitor ingestMonitor;

    public CartEventListener(CartActivityService cartActivityService, DeadLetterPublisher deadLetterPublisher,
                             JsonMapper jsonMapper, IngestMonitor ingestMonitor) {
        this.cartActivityService = cartActivityService;
        this.deadLetterPublisher = deadLetterPublisher;
        this.jsonMapper = jsonMapper;
        this.ingestMonitor = ingestMonitor;
    }

    /**
     * Called with up to 500 messages. Offsets are committed only after this method returns.
     *  1. parse each message; bad ones go to the DLQ
     *  2. keep only the newest event per cart (5 edits to one cart in this batch -> 1 DB write)
     *  3. save the batch in one transaction
     */
    @KafkaListener(topics = "${app.topic}")
    public void onMessages(List<ConsumerRecord<String, String>> records) {
        Map<String, Message> latestPerCart = new HashMap<>();
        for (ConsumerRecord<String, String> record : records) {
            CartEvent event = parse(record);
            if (event != null) {
                latestPerCart.merge(event.cartId(), new Message(record, event),
                        (a, b) -> a.event().version() >= b.event().version() ? a : b);
            }
        }
        List<Message> messages = List.copyOf(latestPerCart.values());
        List<CartEvent> events = messages.stream().map(Message::event).toList();

        try {
            cartActivityService.applyAll(events);
        } catch (DataIntegrityViolationException e) {
            // The DB rejected some row in the batch (bad data, not an outage). Retrying the whole batch
            // would fail forever and block the partition, so save one by one to find the bad message(s).
            applyOneByOne(messages);
        }
        // Any other exception (e.g. DB down) goes to the error handler, which retries the batch.
        ingestMonitor.batchProcessed(events);      // tells the detector how fresh our data is
    }

    private void applyOneByOne(List<Message> messages) {
        for (Message message : messages) {
            try {
                cartActivityService.applyAll(List.of(message.event()));      // own transaction per event
            } catch (DataIntegrityViolationException e) {
                deadLetterPublisher.send(message.record(), "rejected by database: " + e.getMostSpecificCause().getMessage());
            }
        }
    }

    /** Returns null (after sending the message to the DLQ) if the message can never be processed. */
    private CartEvent parse(ConsumerRecord<String, String> record) {
        if (record.value() == null) {
            deadLetterPublisher.send(record, "empty message");
            return null;
        }
        try {
            CartEvent event = jsonMapper.readValue(record.value(), CartEvent.class);
            if (event.hasRequiredFields()) {
                return event;
            }
            deadLetterPublisher.send(record, "missing cartId, owner, status or occurredAt");
        } catch (JacksonException e) {
            deadLetterPublisher.send(record, "invalid JSON: " + e.getOriginalMessage());
        }
        return null;
    }
}
