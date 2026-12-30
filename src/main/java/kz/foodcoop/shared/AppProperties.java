package kz.foodcoop.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;

@ConfigurationProperties("app")
public record AppProperties(ZoneId zone, Jwt jwt, Admin admin, Otp otp, Kaspi kaspi, Pools pools, Sharing sharing,
                            Storage storage, boolean requireHttps, List<String> corsOrigins) {
    public record Jwt(String secret, Duration ttl) {}
    public record Admin(String email, String password) {}
    public record Otp(Duration ttl, int maxAttempts, Duration block, Duration resendAfter, boolean exposeCode) {}
    public record Kaspi(String webhookSecret, boolean sandbox) {}
    public record Pools(Duration paymentTimeout, int searchRadiusM, int mergeRadiusM) {}
    public record Sharing(Duration earlyAccess, Duration reservationHold, int freePerDay) {}
    public record Storage(String type, String localDir, String endpoint, String accessKey, String secretKey, String bucket) {}
}
