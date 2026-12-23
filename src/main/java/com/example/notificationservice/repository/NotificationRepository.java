package com.example.notificationservice.repository;

import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.enums.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Page<Notification> findByRecipientEmailAndStatusOrderByCreatedAtDescIdDesc(
            String recipientEmail, NotificationStatus status, Pageable pageable);

    long countByRecipientEmailAndStatusAndReadAtIsNull(String recipientEmail, NotificationStatus status);

    Optional<Notification> findByIdAndRecipientEmailAndStatus(
            Long id, String recipientEmail, NotificationStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Notification n set n.readAt = :now "
            + "where n.recipientEmail = :email and n.status = :status and n.readAt is null")
    int markAllRead(@Param("email") String email,
                    @Param("status") NotificationStatus status,
                    @Param("now") Instant now);
}