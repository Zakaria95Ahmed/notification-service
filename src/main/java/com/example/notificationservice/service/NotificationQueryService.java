package com.example.notificationservice.service;

import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/** Read API over the notifications table. Only SENT rows of the given recipient are ever visible. */
@Service
@RequiredArgsConstructor
public class NotificationQueryService {

    private final NotificationRepository repository;

    @Transactional(readOnly = true)
    public Page<Notification> list(String recipientEmail, int page, int size) {
        return repository.findByRecipientEmailAndStatusOrderByCreatedAtDescIdDesc(
                recipientEmail, NotificationStatus.SENT, PageRequest.of(page, size));
    }

    @Transactional(readOnly = true)
    public long unreadCount(String recipientEmail) {
        return repository.countByRecipientEmailAndStatusAndReadAtIsNull(recipientEmail, NotificationStatus.SENT);
    }

    /** Idempotent: an already-read notification keeps its original readAt. Empty = not found for this user. */
    @Transactional
    public Optional<Notification> markRead(String recipientEmail, Long id) {
        Optional<Notification> found = repository.findByIdAndRecipientEmailAndStatus(
                id, recipientEmail, NotificationStatus.SENT);
        found.ifPresent(n -> {
            if (n.getReadAt() == null) {
                n.setReadAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
            }
        });
        return found;
    }

    @Transactional
    public int markAllRead(String recipientEmail) {
        return repository.markAllRead(recipientEmail, NotificationStatus.SENT,
                Instant.now().truncatedTo(ChronoUnit.MICROS));
    }
}