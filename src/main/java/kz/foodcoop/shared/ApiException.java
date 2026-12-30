package kz.foodcoop.shared;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/** A business error. {@code code} is stable for clients; the text comes from messages_*.properties (kk / ru). */
@Getter
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final transient Object[] args;

    public ApiException(HttpStatus status, String code, Object... args) {
        super(code);
        this.status = status;
        this.code = code;
        this.args = args;
    }

    public static ApiException badRequest(String code, Object... args) { return new ApiException(HttpStatus.BAD_REQUEST, code, args); }
    public static ApiException conflict(String code, Object... args) { return new ApiException(HttpStatus.CONFLICT, code, args); }
    public static ApiException forbidden(String code) { return new ApiException(HttpStatus.FORBIDDEN, code); }
    public static ApiException unauthorized(String code) { return new ApiException(HttpStatus.UNAUTHORIZED, code); }
    public static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND"); }
}
