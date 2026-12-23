package com.example.notificationservice.idempotency;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotency markers: one row per (eventId, handlerName). Joins the caller's transaction,
 * so a handler failure rolls the marker back and the retry can process the event again.
 */
@Service
@Transactional
public class ProcessedEventStore {

    @PersistenceContext
    private EntityManager entityManager;

    /** @return true if this (eventId, handler) pair was not seen before. */
    public boolean markProcessed(String eventId, String handlerName) {
        int rows = entityManager.createNativeQuery(
                        "INSERT INTO processed_events (event_id, handler_name, processed_at) "
                                + "VALUES (:eventId, :handlerName, now()) "
                                + "ON CONFLICT (event_id, handler_name) DO NOTHING")
                .setParameter("eventId", eventId)
                .setParameter("handlerName", handlerName)
                .executeUpdate();
        return rows == 1;
    }

    public int deleteOlderThanDays(int days) {
        return entityManager.createNativeQuery(
                        "DELETE FROM processed_events WHERE processed_at < (now() - make_interval(0, 0, 0, CAST(:days AS integer)))")
                .setParameter("days", days)
                .executeUpdate();
    }
}
