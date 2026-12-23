package com.example.notificationservice.controller;

import com.example.notificationservice.dto.ApiResponse;
import com.example.notificationservice.dto.NotificationResponse;
import com.example.notificationservice.dto.ReadAllResponse;
import com.example.notificationservice.dto.UnreadCountResponse;
import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.service.NotificationQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    static final int MAX_SIZE = 100;

    private final NotificationQueryService service;

    @GetMapping
    public ResponseEntity<ApiResponse<List<NotificationResponse>>> list(
            Authentication authentication,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            return ResponseEntity.badRequest().body(new ApiResponse<List<NotificationResponse>>(
                    400, "Invalid page or size (page >= 0, 1 <= size <= 100)", null));
        }
        Page<Notification> result = service.list(authentication.getName(), page, size);
        List<NotificationResponse> items = result.getContent().stream().map(NotificationResponse::from).toList();
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(result.getTotalElements()))
                .body(new ApiResponse<List<NotificationResponse>>(200, "Notifications retrieved", items));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<ApiResponse<UnreadCountResponse>> unreadCount(Authentication authentication) {
        long count = service.unreadCount(authentication.getName());
        return ResponseEntity.ok(new ApiResponse<UnreadCountResponse>(
                200, "Unread count retrieved", new UnreadCountResponse(count)));
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<ApiResponse<NotificationResponse>> markRead(
            Authentication authentication,
            @PathVariable("id") Long id
    ) {
        return service.markRead(authentication.getName(), id)
                .map(n -> ResponseEntity.ok(new ApiResponse<NotificationResponse>(
                        200, "Notification marked as read", NotificationResponse.from(n))))
                .orElseGet(() -> ResponseEntity.status(404).body(new ApiResponse<NotificationResponse>(
                        404, "Notification not found", null)));
    }

    @PostMapping("/read-all")
    public ResponseEntity<ApiResponse<ReadAllResponse>> readAll(Authentication authentication) {
        int updated = service.markAllRead(authentication.getName());
        return ResponseEntity.ok(new ApiResponse<ReadAllResponse>(
                200, "Notifications marked as read", new ReadAllResponse(updated)));
    }
}