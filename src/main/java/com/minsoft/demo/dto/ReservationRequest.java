package com.minsoft.demo.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * 예약 등록(POST)·전체 수정(PUT) 요청 본문 — OpenAPI ReservationRequest 와 1:1.
 *
 * <p>형식·길이·범위 제약은 Bean Validation({@code @Valid})이 422 로 처리하고,
 * 유형·상태 enum, 희망일시 해석·과거 날짜 규칙은 서비스 계층이 같은 422 봉투로 검증한다.
 */
@Getter
@Setter
public class ReservationRequest {

    /** INQUIRY · RESERVATION · AS */
    private String type;

    @NotBlank(message = "고객명을 입력해 주세요.")
    @Size(min = 2, max = 30, message = "고객명은 2~30자로 입력해 주세요.")
    private String customerName;

    @NotBlank(message = "연락처를 입력해 주세요.")
    @Pattern(regexp = "^010-\\d{4}-\\d{4}$", message = "휴대폰 번호는 010-0000-0000 형식으로 입력해 주세요.")
    private String phone;

    @NotBlank(message = "제목을 입력해 주세요.")
    @Size(min = 2, max = 80, message = "제목은 2~80자로 입력해 주세요.")
    private String title;

    /** ISO-8601 date-time 문자열. 예: 2026-12-30T10:00:00+09:00 · 2026-12-30T10:00(KST로 해석) */
    @NotBlank(message = "희망 일시를 입력해 주세요.")
    private String desiredAt;

    /** 생략 시 RECEIVED */
    private String status;

    @Size(max = 20, message = "담당자는 20자 이내로 입력해 주세요.")
    private String assignee;

    @Min(value = 0, message = "금액은 0원 ~ 10,000,000원 범위로 입력해 주세요.")
    @Max(value = 10000000, message = "금액은 0원 ~ 10,000,000원 범위로 입력해 주세요.")
    private Integer amount;

    @Size(max = 300, message = "메모는 300자 이내로 입력해 주세요.")
    private String memo;
}
