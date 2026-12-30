package kz.foodcoop.users.internal;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.shared.AppProperties;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;

/** Issues and reads JWTs (NFR-04). A registration token only proves a phone number and gives no access. */
@Component
class TokenService {
    static final String PURPOSE = "purpose";
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Clock clock;
    private final Duration ttl;

    TokenService(AppProperties props, Clock clock) {
        byte[] secret = props.jwt().secret().getBytes(StandardCharsets.UTF_8);
        if (secret.length < 32) throw new IllegalStateException("JWT_SECRET must have at least 32 characters");
        var key = new SecretKeySpec(secret, "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        this.clock = clock;
        this.ttl = props.jwt().ttl();
    }

    JwtDecoder decoder() { return decoder; }

    String access(long userId) { return issue(String.valueOf(userId), "access", ttl); }

    String registration(String phone) { return issue(phone, "registration", Duration.ofMinutes(15)); }

    String phoneFrom(String registrationToken) {
        try {
            Jwt jwt = decoder.decode(registrationToken);
            if ("registration".equals(jwt.getClaimAsString(PURPOSE))) return jwt.getSubject();
        } catch (JwtException ignored) {
            // falls through to the same answer as a token of the wrong kind
        }
        throw ApiException.unauthorized("REGISTRATION_TOKEN");
    }

    private String issue(String subject, String purpose, Duration life) {
        var now = clock.instant();
        var claims = JwtClaimsSet.builder().subject(subject).claim(PURPOSE, purpose).issuedAt(now).expiresAt(now.plus(life)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
