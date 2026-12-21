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
    public Map<String, Object> list(@AuthenticationPrincipal Long userId) {
        List<NotificationView> data = notifications.list(userId);
        return Map.of("data", data, "meta", Map.of("unreadCount", notifications.unreadCount(userId)));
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
