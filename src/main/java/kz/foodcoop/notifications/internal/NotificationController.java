package kz.foodcoop.notifications.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import kz.foodcoop.shared.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;

@Tag(name = "8. Notifications and analytics")
@RestController
@RequestMapping("/api/me/notifications")
@RequiredArgsConstructor
class NotificationController {
    private final JdbcClient jdbc;

    record NotificationDto(long id, String type, String textKk, String textRu, Long refId, OffsetDateTime createdAt, boolean read) {}

    @GetMapping
    List<NotificationDto> list() {
        return jdbc.sql("""
                SELECT id, type, text_kk, text_ru, ref_id, created_at, read_at IS NOT NULL AS "read"
                FROM notifications.notification WHERE user_id = :u ORDER BY id DESC LIMIT 100""")
                .param("u", CurrentUser.get().id()).query(NotificationDto.class).list();
    }

    @PostMapping("/read")
    void readAll() {
        jdbc.sql("UPDATE notifications.notification SET read_at = now() WHERE user_id = :u AND read_at IS NULL")
                .param("u", CurrentUser.get().id()).update();
    }
}
