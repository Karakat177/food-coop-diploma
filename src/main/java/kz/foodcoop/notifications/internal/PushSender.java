package kz.foodcoop.notifications.internal;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Port for push messages. The real one is Firebase Cloud Messaging; it needs a Firebase project and its key. */
interface PushSender {
    void send(long userId, String textKk, String textRu);
}

@Slf4j
@Component
class LoggingPushSender implements PushSender {
    @Override
    public void send(long userId, String textKk, String textRu) { log.info("Push stub for user {}: {}", userId, textRu); }
}
