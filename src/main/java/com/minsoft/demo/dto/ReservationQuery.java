package com.minsoft.demo.dto;

import com.minsoft.demo.common.ApiException;
import com.minsoft.demo.domain.ReservationStatus;
import com.minsoft.demo.domain.ReservationType;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 목록 조회·CSV 내보내기의 검색 조건(OpenAPI listReservations / exportReservations 파라미터).
 * 목록 파라미터를 검증하고, 잘못된 값이면 400 INVALID_PARAMETER 봉투를 만든다.
 */
public final class ReservationQuery {

    public static final String SORT_CREATED_DESC = "createdAt,desc";
    public static final String SORT_DESIRED_ASC = "desiredAt,asc";
    public static final String SORT_AMOUNT_DESC = "amount,desc";

    private static final List<String> ALLOWED_SORTS = List.of(SORT_CREATED_DESC, SORT_DESIRED_ASC, SORT_AMOUNT_DESC);

    private final String q;
    private final List<ReservationStatus> statuses;
    private final ReservationType type;
    private final LocalDate from;
    private final LocalDate to;
    private final LocalDate createdFrom;
    private final LocalDate createdTo;
    private final int page;
    private final int size;
    private final String sort;

    private ReservationQuery(String q, List<ReservationStatus> statuses, ReservationType type,
                             LocalDate from, LocalDate to, LocalDate createdFrom, LocalDate createdTo,
                             int page, int size, String sort) {
        this.q = q;
        this.statuses = statuses;
        this.type = type;
        this.from = from;
        this.to = to;
        this.createdFrom = createdFrom;
        this.createdTo = createdTo;
        this.page = page;
        this.size = size;
        this.sort = sort;
    }

    public static ReservationQuery of(String q, String status, String type,
                                      LocalDate from, LocalDate to, LocalDate createdFrom, LocalDate createdTo,
                                      int page, int size, String sort) {
        if (page < 0) {
            throw invalid("page", String.valueOf(page));
        }
        if (size < 1 || size > 100) {
            throw invalid("size", String.valueOf(size));
        }
        List<ReservationStatus> statuses = new ArrayList<>();
        if (StringUtils.hasText(status)) {
            for (String token : status.split(",")) {
                String trimmed = token.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                ReservationStatus parsed = parseStatus(trimmed);
                if (parsed == null) {
                    throw invalid("status", status);
                }
                statuses.add(parsed);
            }
        }
        ReservationType parsedType = null;
        if (StringUtils.hasText(type)) {
            parsedType = parseType(type.trim());
            if (parsedType == null) {
                throw invalid("type", type);
            }
        }
        String safeSort = StringUtils.hasText(sort) ? sort.trim() : SORT_CREATED_DESC;
        if (!ALLOWED_SORTS.contains(safeSort)) {
            throw invalid("sort", sort);
        }
        return new ReservationQuery(q == null ? "" : q.trim(), List.copyOf(statuses), parsedType,
                from, to, createdFrom, createdTo, page, size, safeSort);
    }

    private static ReservationStatus parseStatus(String value) {
        try {
            return ReservationStatus.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static ReservationType parseType(String value) {
        try {
            return ReservationType.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static ApiException invalid(String field, String rejectedValue) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER",
                "검색 조건을 확인해 주세요. (" + field + ")",
                List.of(new FieldErrorItem(field, rejectedValue == null ? "" : rejectedValue, "허용되지 않은 값입니다.")));
    }

    public String getQ() {
        return q;
    }

    public List<ReservationStatus> getStatuses() {
        return statuses;
    }

    public ReservationType getType() {
        return type;
    }

    public LocalDate getFrom() {
        return from;
    }

    public LocalDate getTo() {
        return to;
    }

    public LocalDate getCreatedFrom() {
        return createdFrom;
    }

    public LocalDate getCreatedTo() {
        return createdTo;
    }

    public int getPage() {
        return page;
    }

    public int getSize() {
        return size;
    }

    public String getSort() {
        return sort;
    }
}
