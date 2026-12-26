package com.minsoft.demo.dto;

/**
 * 오류 봉투의 필드 오류 항목 — OpenAPI FieldErrorItem { field, rejectedValue, reason }.
 */
public record FieldErrorItem(String field, String rejectedValue, String reason) {
}
