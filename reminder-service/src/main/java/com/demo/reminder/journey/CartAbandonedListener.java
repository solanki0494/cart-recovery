package com.demo.reminder.journey;

import com.demo.reminder.dto.CartAbandonedEvent;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Unparseable messages go to the DLQ; other failures are retried (see KafkaConfig). */
@Component
public class CartAbandonedListener {

    private final JourneyService journeyService;
    private final JsonMapper jsonMapper;

    public CartAbandonedListener(JourneyService journeyService, JsonMapper jsonMapper) {
        this.journeyService = journeyService;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(topics = "${app.topic}")
    public void onMessage(String value) {
        journeyService.onAbandoned(jsonMapper.readValue(value, CartAbandonedEvent.class));
    }
}
