package com.minsoft.demo.common;

import com.minsoft.demo.dto.FieldErrorItem;
import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * 공통 오류 봉투(ErrorResponse)로 바로 변환되는 예외.
 * 상태·코드·메시지·필드 오류를 담고, GlobalExceptionHandler 가 traceId·timestamp·path 를 붙인다.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final List<FieldErrorItem> fieldErrors;

    public ApiException(HttpStatus status, String code, String message, List<FieldErrorItem> fieldErrors) {
        super(message);
        this.status = status;
        this.code = code;
        this.fieldErrors = fieldErrors == null ? List.of() : List.copyOf(fieldErrors);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public List<FieldErrorItem> getFieldErrors() {
        return fieldErrors;
    }
}
