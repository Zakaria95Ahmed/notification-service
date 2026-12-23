package com.example.notificationservice.support;

import com.novabank.contracts.events.BalanceChangedEvent;
import com.novabank.contracts.events.UserRegisteredEvent;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/** Builds contract events through JSON so tests do not depend on builder field types. */
public final class TestEvents {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private TestEvents() {
    }

    private static void put(Map<String, Object> m, String k, Object v) {
        if (v != null) {
            m.put(k, v);
        }
    }

    public static String userRegisteredJson(String eventId, String email) {
        Map<String, Object> m = new LinkedHashMap<>();
        put(m, "eventId", eventId);
        put(m, "email", email);
        put(m, "firstName", "Ada");
        put(m, "lastName", "Lovelace");
        put(m, "accountNumber", "0010000001");
        put(m, "bankName", "NOVA BANK");
        put(m, "occurredAt", "2025-01-01T10:00:00Z");
        return MAPPER.writeValueAsString(m);
    }

    public static UserRegisteredEvent userRegistered(String eventId, String email) {
        return MAPPER.readValue(userRegisteredJson(eventId, email), UserRegisteredEvent.class);
    }

    public static String balanceChangedJson(String eventId, String ownerEmail, String direction,
                                            String amount, String reference, String currency) {
        Map<String, Object> m = new LinkedHashMap<>();
        put(m, "eventId", eventId);
        put(m, "accountNumber", "0010000001");
        put(m, "ownerEmail", ownerEmail);
        put(m, "direction", direction);
        put(m, "type", "DEPOSIT");
        put(m, "amount", amount);
        put(m, "balanceAfter", "125.5000");
        put(m, "currency", currency);
        put(m, "transactionReference", reference);
        put(m, "occurredAt", "2025-01-01T10:00:00Z");
        return MAPPER.writeValueAsString(m);
    }

    public static String balanceChangedJson(String eventId, String ownerEmail, String direction,
                                            String amount, String reference) {
        return balanceChangedJson(eventId, ownerEmail, direction, amount, reference, "USD");
    }

    public static BalanceChangedEvent balanceChanged(String eventId, String ownerEmail, String direction,
                                                     String amount, String reference, String currency) {
        return MAPPER.readValue(balanceChangedJson(eventId, ownerEmail, direction, amount, reference, currency),
                BalanceChangedEvent.class);
    }

    public static BalanceChangedEvent balanceChanged(String eventId, String ownerEmail, String direction,
                                                     String amount, String reference) {
        return balanceChanged(eventId, ownerEmail, direction, amount, reference, "USD");
    }
}
