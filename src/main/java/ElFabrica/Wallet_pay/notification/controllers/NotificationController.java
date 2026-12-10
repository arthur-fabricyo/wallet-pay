package ElFabrica.Wallet_pay.notification.controllers;

import ElFabrica.Wallet_pay.notification.dto.NotificationPageResponseDTO;
import ElFabrica.Wallet_pay.notification.dto.NotificationResponseDTO;
import ElFabrica.Wallet_pay.notification.service.NotificationHistoryService;
import ElFabrica.Wallet_pay.notification.service.NotificationHistoryService.HistoryPage;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The user's notification history (in-app inbox), newest first. */
@RestController
@RequestMapping("/notifications")
public class NotificationController {

    private final NotificationHistoryService service;

    public NotificationController(NotificationHistoryService service) {
        this.service = service;
    }

    @GetMapping
    ResponseEntity<NotificationPageResponseDTO> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean unreadOnly
    ) {
        HistoryPage result = service.list(UUID.fromString(jwt.getSubject()), page, size, unreadOnly);
        return ResponseEntity.ok(new NotificationPageResponseDTO(
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages(),
                result.unread(),
                result.items().stream()
                        .map(item -> new NotificationResponseDTO(item.id(), item.kind(), item.title(), item.body(),
                                item.createdAt(), item.readAt()))
                        .toList()
        ));
    }

    @PostMapping("/{id}/read")
    ResponseEntity<Void> markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.markRead(UUID.fromString(jwt.getSubject()), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/read")
    ResponseEntity<Void> markAllRead(@AuthenticationPrincipal Jwt jwt) {
        service.markAllRead(UUID.fromString(jwt.getSubject()));
        return ResponseEntity.noContent().build();
    }
}
