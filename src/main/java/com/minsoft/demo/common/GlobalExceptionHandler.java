package com.minsoft.demo.common;

import com.minsoft.demo.dto.ErrorResponse;
import com.minsoft.demo.dto.FieldErrorItem;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 모든 오류를 공통 봉투(ApiError)로 통일한다.
 * 422 VALIDATION_ERROR · 409 DUPLICATE_RESERVATION · 404 RESERVATION_NOT_FOUND · 400 INVALID_PARAMETER.
 * 응답의 traceId 는 TraceIdFilter 가 MDC 에 심은 값과 같고 X-Trace-Id 헤더와도 같다.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 정적 데모(validate 순서)와 같은 필드 오류 정렬: type · status · customerName · phone · title · desiredAt · assignee · amount · memo */
    private static final List<String> FIELD_ORDER =
            List.of("type", "status", "customerName", "phone", "title", "desiredAt", "assignee", "amount", "memo");

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException ex, HttpServletRequest request) {
        return build(ex.getStatus(), ex.getCode(), ex.getMessage(), request, ex.getFieldErrors());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String, FieldError> chosen = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            FieldError previous = chosen.get(fieldError.getField());
            if (previous == null) {
                chosen.put(fieldError.getField(), fieldError);
            } else if (isBlankViolation(fieldError.getCode()) && !isBlankViolation(previous.getCode())) {
                // 빈 값이면 NotBlank/NotNull 오류 하나만 남긴다 (Pattern·Size 오류가 같은 필드에 겹쳐 나오지 않게).
                chosen.put(fieldError.getField(), fieldError);
            }
        }
        List<FieldErrorItem> items = new ArrayList<>();
        for (FieldError fieldError : chosen.values()) {
            items.add(new FieldErrorItem(
                    fieldError.getField(),
                    fieldError.getRejectedValue() == null ? "" : String.valueOf(fieldError.getRejectedValue()),
                    fieldError.getDefaultMessage()));
        }
        items.sort(Comparator.comparingInt((FieldErrorItem item) -> fieldRank(item.field())));
        return build(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", "입력값을 확인해 주세요.", request, items);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        String field = ex.getName();
        String rejected = ex.getValue() == null ? "" : String.valueOf(ex.getValue());
        return build(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "검색 조건을 확인해 주세요. (" + field + ")", request,
                List.of(new FieldErrorItem(field, rejected, "허용되지 않은 값입니다.")));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleNotReadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "요청 본문을 읽을 수 없습니다. (body)", request,
                List.of(new FieldErrorItem("body", "", "요청 본문(JSON) 형식이 올바르지 않습니다.")));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND",
                "요청한 경로를 찾을 수 없습니다. (" + request.getMethod() + " " + request.getRequestURI() + ")",
                request, List.of());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex,
                                                                  HttpServletRequest request) {
        return build(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED",
                "지원하지 않는 HTTP 메서드입니다. (" + request.getMethod() + " " + request.getRequestURI() + ")",
                request, List.of());
    }

    /** 낙관적 락(@Version) 충돌 — 같은 행을 두 요청이 동시에 수정한 경우. */
    @ExceptionHandler({ObjectOptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<ErrorResponse> handleOptimisticLock(Exception ex, HttpServletRequest request) {
        log.warn("[{}] optimistic lock conflict: {}", TraceIdFilter.currentTraceId(), ex.getMessage());
        return build(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                "다른 요청이 먼저 수정했습니다. 새로고침 후 다시 시도해 주세요.", request, List.of());
    }

    /** 유니크 인덱스(uk_reservation_active_slot) 위반이 다른 경로로 올라온 경우의 최종 방어선. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.warn("[{}] data integrity violation: {}", TraceIdFilter.currentTraceId(), ex.getMostSpecificCause().getMessage());
        return build(HttpStatus.CONFLICT, "DUPLICATE_RESERVATION",
                "같은 연락처·같은 시간에 이미 접수된 예약이 있습니다.", request, List.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("[{}] unhandled exception", TraceIdFilter.currentTraceId(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "서버 내부 오류가 발생했습니다.", request, List.of());
    }

    private static boolean isBlankViolation(String code) {
        return "NotBlank".equals(code) || "NotNull".equals(code);
    }

    private static int fieldRank(String field) {
        int index = FIELD_ORDER.indexOf(field);
        return index >= 0 ? index : FIELD_ORDER.size();
    }

    private ResponseEntity<ErrorResponse> build(HttpStatus status, String code, String message,
                                                HttpServletRequest request, List<FieldErrorItem> fieldErrors) {
        ErrorResponse body = ErrorResponse.of(status.value(), code, message, request.getRequestURI(),
                fieldErrors, TraceIdFilter.currentTraceId());
        return ResponseEntity.status(status).body(body);
    }
}
