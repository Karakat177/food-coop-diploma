package kz.foodcoop.shared;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;
import java.util.TreeMap;

@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class ErrorHandler {
    private final MessageSource messages;

    public record ApiError(String code, String message, Map<String, String> fields) {}

    public ApiError error(String code, Object... args) {
        return new ApiError(code, messages.getMessage(code, args, code, LocaleContextHolder.getLocale()), null);
    }

    @ExceptionHandler
    ResponseEntity<ApiError> business(ApiException e) {
        return ResponseEntity.status(e.getStatus()).body(error(e.getCode(), e.getArgs()));
    }

    @ExceptionHandler
    ResponseEntity<ApiError> invalid(MethodArgumentNotValidException e) {
        var fields = new TreeMap<String, String>();
        e.getBindingResult().getFieldErrors().forEach(f -> fields.put(f.getField(), f.getDefaultMessage()));
        e.getBindingResult().getGlobalErrors().forEach(g -> fields.put(g.getObjectName(), g.getDefaultMessage()));
        return ResponseEntity.badRequest().body(new ApiError("VALIDATION", error("VALIDATION").message(), fields));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, HandlerMethodValidationException.class})
    ResponseEntity<ApiError> unreadable(Exception e) {
        return ResponseEntity.badRequest().body(error("VALIDATION"));
    }

    @ExceptionHandler
    ResponseEntity<ApiError> denied(AccessDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error("ACCESS_DENIED"));
    }

    /** A unique or check constraint stopped the change: two requests raced for the same thing. */
    @ExceptionHandler
    ResponseEntity<ApiError> constraint(DataIntegrityViolationException e) {
        log.warn("Constraint violation: {}", e.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(error("CONFLICT"));
    }

    @ExceptionHandler
    ResponseEntity<ApiError> other(Exception e) {
        if (e instanceof ErrorResponse r) { // 404, 405, 413, 415 raised by Spring MVC
            return ResponseEntity.status(r.getStatusCode()).body(error(r.getStatusCode().value() == 404 ? "NOT_FOUND" : "VALIDATION"));
        }
        log.error("Unexpected error", e);
        return ResponseEntity.internalServerError().body(error("INTERNAL"));
    }
}
