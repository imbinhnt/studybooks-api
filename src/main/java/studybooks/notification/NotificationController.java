package studybooks.notification;

import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import studybooks.notification.NotificationService.NotificationView;

@RestController
@RequestMapping("/api/v1/me/notifications")
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public Map<String, Object> list(@AuthenticationPrincipal Long userId,
                                    @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
                                    @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int size,
                                    @org.springframework.web.bind.annotation.RequestParam(required = false) String status) {
        List<NotificationView> all = notifications.list(userId).stream()
                .filter(n -> status == null || status.isBlank()
                        || ("UNREAD".equals(status) && !n.read())
                        || ("READ".equals(status) && n.read()))
                .toList();
        Map<String, Object> meta = new java.util.HashMap<>(
                studybooks.common.Paging.meta(all.size(), page, size));
        meta.put("unreadCount", notifications.unreadCount(userId));
        return Map.of("data", studybooks.common.Paging.slice(all, page, size), "meta", meta);
    }

    @PostMapping("/{id}/read")
    public Map<String, Object> read(@AuthenticationPrincipal Long userId, @PathVariable long id) {
        notifications.markRead(userId, id);
        return Map.of("data", Map.of("id", id, "read", true),
                "meta", Map.of("unreadCount", notifications.unreadCount(userId)));
    }

    @PostMapping("/read-all")
    public Map<String, Object> readAll(@AuthenticationPrincipal Long userId) {
        notifications.markAllRead(userId);
        return Map.of("data", Map.of("read", true), "meta", Map.of("unreadCount", 0));
    }
}
