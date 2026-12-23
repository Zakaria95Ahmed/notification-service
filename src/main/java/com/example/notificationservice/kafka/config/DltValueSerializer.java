package com.example.notificationservice.kafka.config;

import org.apache.kafka.common.serialization.Serializer;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/** Serializer for the dead-letter template: raw bytes/strings pass through, objects become JSON. */
public class DltValueSerializer implements Serializer<Object> {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Override
    public byte[] serialize(String topic, Object data) {
        if (data == null) {
            return null;
        }
        if (data instanceof byte[] bytes) {
            return bytes;
        }
        if (data instanceof String s) {
            return s.getBytes(StandardCharsets.UTF_8);
        }
        return mapper.writeValueAsBytes(data);
    }
}
