package kz.foodcoop.users.internal;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Port for SMS. A real provider (Firebase Phone Auth or a local one) is another implementation of this interface. */
interface SmsSender {
    void send(String phone, String text);
}

@Slf4j
@Component
class LoggingSmsSender implements SmsSender {
    @Override
    public void send(String phone, String text) {
        // the code itself is never written to the log
        log.info("SMS stub: message for {}***", phone.substring(0, 5));
    }
}
