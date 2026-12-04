package com.demo.reminder.sender;

import com.demo.reminder.dto.ReminderSendEvent;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Stand-in for the separate notification-sender service: consumes reminder-send and hands each
 * reminder to the channel strategy. Own consumer group, so it reads the topic independently.
 */
@Component
public class ReminderSender {

    private final Map<Channel, NotificationChannel> channels = new EnumMap<>(Channel.class);
    private final JsonMapper jsonMapper;

    public ReminderSender(List<NotificationChannel> channelList, JsonMapper jsonMapper) {
        for (NotificationChannel channel : channelList) {
            channels.put(channel.channel(), channel);
        }
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(topics = "${app.send-topic}", groupId = "notification-sender")
    public void onMessage(String value) {
        ReminderSendEvent event = jsonMapper.readValue(value, ReminderSendEvent.class);
        channels.get(Channel.forVariant(event.variant())).send(event);
    }
}
