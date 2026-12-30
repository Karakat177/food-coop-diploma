package kz.foodcoop.users.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import kz.foodcoop.shared.AppProperties;
import kz.foodcoop.shared.CurrentUser;
import kz.foodcoop.shared.ErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;
import java.util.List;

@Configuration
@EnableMethodSecurity
class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean
    JwtDecoder jwtDecoder(TokenService tokens) { return tokens.decoder(); }

    @Bean
    SecurityFilterChain api(HttpSecurity http, AppProperties props, AppUserRepository users, ErrorHandler errors, ObjectMapper json) throws Exception {
        if (props.requireHttps()) http.requiresChannel(c -> c.anyRequest().requiresSecure());
        return http
                .csrf(AbstractHttpConfigurer::disable) // no cookies: every request carries a bearer token
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/auth/**", "/api/payments/webhook", "/swagger/**", "/swagger-ui/**",
                                "/v3/api-docs/**", "/actuator/health", "/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/districts", "/api/files/photos/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.jwtAuthenticationConverter(jwt -> authenticate(jwt, users)))
                        .authenticationEntryPoint((req, res, e) -> write(res, json, 401, errors.error("UNAUTHORIZED"))))
                .exceptionHandling(x -> x
                        .authenticationEntryPoint((req, res, e) -> write(res, json, 401, errors.error("UNAUTHORIZED")))
                        .accessDeniedHandler((req, res, e) -> write(res, json, 403, errors.error("ACCESS_DENIED"))))
                .build();
    }

    /** The user is read on every request, so blocking or approving an account works immediately. */
    private static UsernamePasswordAuthenticationToken authenticate(Jwt jwt, AppUserRepository users) {
        if (!"access".equals(jwt.getClaimAsString(TokenService.PURPOSE))) throw new DisabledException("wrong token");
        AppUser user = users.findById(Long.valueOf(jwt.getSubject()))
                .filter(u -> u.getStatus() != AppUser.Status.BLOCKED)
                .orElseThrow(() -> new DisabledException("blocked"));
        // a supplier or retailer waiting for approval can sign in but has no role yet (FR-02)
        String authority = user.getStatus() == AppUser.Status.ACTIVE ? "ROLE_" + user.getRole() : "ROLE_PENDING";
        return new UsernamePasswordAuthenticationToken(new CurrentUser(user.getId(), user.getRole()), null,
                List.of(new SimpleGrantedAuthority(authority)));
    }

    private static void write(HttpServletResponse res, ObjectMapper json, int status, Object body) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        json.writeValue(res.getWriter(), body);
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(AppProperties props) {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(props.corsOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept-Language"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
