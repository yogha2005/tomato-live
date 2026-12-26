package com.tomato.live.common.error;

import com.tomato.live.common.api.ApiError;
import com.tomato.live.identity.application.EmailAlreadyRegisteredException;
import com.tomato.live.order.domain.OrderAccessDeniedException;
import com.tomato.live.payment.application.InvalidWebhookPayloadException;
import com.tomato.live.payment.application.InvalidWebhookSignatureException;
import com.tomato.live.payment.application.WebhookEventConflictException;
import com.tomato.live.tracking.domain.OrderTrackingAccessDeniedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleInvalidBody(MethodArgumentNotValidException exception,
                                                       HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            fields.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.badRequest().body(ApiError.validation(
                400, "Bad Request", "Request validation failed", request.getRequestURI(), fields));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(ConstraintViolationException exception,
                                                                HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getConstraintViolations().forEach(violation ->
                fields.putIfAbsent(violation.getPropertyPath().toString(), violation.getMessage()));
        return ResponseEntity.badRequest().body(ApiError.validation(
                400, "Bad Request", "Request validation failed", request.getRequestURI(), fields));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableBody(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(ApiError.of(
                400, "Bad Request", "Request body is missing or malformed", request.getRequestURI()));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiError> handleMissingHeader(MissingRequestHeaderException exception,
                                                         HttpServletRequest request) {
        return ResponseEntity.badRequest().body(ApiError.validation(
                400, "Bad Request", "Required request header is missing", request.getRequestURI(),
                Map.of(exception.getHeaderName(), "Required header is missing")));
    }

    @ExceptionHandler(OrderAccessDeniedException.class)
    public ResponseEntity<ApiError> handleOrderAccessDenied(OrderAccessDeniedException exception,
                                                             HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiError.of(
                403, "Forbidden", exception.getMessage(), request.getRequestURI()));
    }

        @ExceptionHandler(OrderTrackingAccessDeniedException.class)
        public ResponseEntity<ApiError> handleTrackingAccessDenied(OrderTrackingAccessDeniedException exception,
                                                                                                                                 HttpServletRequest request) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiError.of(
                                403, "Forbidden", exception.getMessage(), request.getRequestURI()));
        }

        @ExceptionHandler(AccessDeniedException.class)
        public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException exception,
                                                                                                                HttpServletRequest request) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiError.of(
                                403, "Forbidden", "You do not have permission to access this resource", request.getRequestURI()));
        }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleConcurrentUpdate(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(
                409, "Conflict", "The order was changed by another request; reload and retry", request.getRequestURI()));
    }

    @ExceptionHandler(InvalidWebhookSignatureException.class)
    public ResponseEntity<ApiError> handleInvalidWebhookSignature(InvalidWebhookSignatureException exception,
                                                                   HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiError.of(
                401, "Unauthorized", exception.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(InvalidWebhookPayloadException.class)
    public ResponseEntity<ApiError> handleInvalidWebhookPayload(InvalidWebhookPayloadException exception,
                                                                 HttpServletRequest request) {
        return ResponseEntity.badRequest().body(ApiError.of(
                400, "Bad Request", exception.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(WebhookEventConflictException.class)
    public ResponseEntity<ApiError> handleWebhookEventConflict(WebhookEventConflictException exception,
                                                                HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(
                409, "Conflict", exception.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(EmailAlreadyRegisteredException.class)
    public ResponseEntity<ApiError> handleDuplicateEmail(EmailAlreadyRegisteredException exception,
                                                          HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(
                409, "Conflict", exception.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataIntegrityViolation(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(
                409, "Conflict", "The request conflicts with existing data", request.getRequestURI()));
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiError> handleBadCredentials(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiError.of(
                401, "Unauthorized", "Invalid email or password", request.getRequestURI()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> handleResponseStatus(ResponseStatusException exception,
                                                          HttpServletRequest request) {
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        String message = exception.getReason() == null ? status.getReasonPhrase() : exception.getReason();
        return ResponseEntity.status(status).body(ApiError.of(
                status.value(), status.getReasonPhrase(), message, request.getRequestURI()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception exception, HttpServletRequest request) {
        LOGGER.error("Unhandled request failure for {} ({})",
                request.getRequestURI(), exception.getClass().getSimpleName());
        return ResponseEntity.internalServerError().body(ApiError.of(
                500, "Internal Server Error", "An unexpected error occurred", request.getRequestURI()));
    }
}