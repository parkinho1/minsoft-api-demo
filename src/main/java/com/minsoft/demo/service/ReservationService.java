package com.minsoft.demo.service;

import com.minsoft.demo.common.ApiException;
import com.minsoft.demo.domain.Reservation;
import com.minsoft.demo.domain.ReservationStatus;
import com.minsoft.demo.domain.ReservationType;
import com.minsoft.demo.dto.DashboardSummaryResponse;
import com.minsoft.demo.dto.FieldErrorItem;
import com.minsoft.demo.dto.PageResponse;
import com.minsoft.demo.dto.ReservationQuery;
import com.minsoft.demo.dto.ReservationRequest;
import com.minsoft.demo.dto.ReservationResponse;
import com.minsoft.demo.repository.ReservationRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 문의·예약 비즈니스 로직.
 *
 * <ul>
 *   <li>중복 예약: 같은 연락처 + 같은 희망일시(분)에 취소가 아닌 건이 있으면 409.
 *       먼저 조회(activeSlot)해서 기존 예약번호를 안내하고, 동시 요청 경쟁은 DB 유니크 인덱스(uk_reservation_active_slot)가 막는다.
 *       제약 위반(DataIntegrityViolationException)은 409 DUPLICATE_RESERVATION 으로 변환한다.</li>
 *   <li>낙관적 락: 예약 행의 {@code @Version} 으로 동시 수정 충돌을 감지한다(409 CONCURRENT_MODIFICATION).</li>
 *   <li>CSV: UTF-8 BOM + CRLF, 쉼표·따옴표·줄바꿈 이스케이프, 수식 인젝션(= + - @) 방어.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class ReservationService {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private static final ZoneOffset KST_OFFSET = ZoneOffset.ofHours(9);
    private static final DateTimeFormatter MINUTE_KEY = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
    private static final DateTimeFormatter CSV_DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Pattern LOCAL_MINUTE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}$");
    private static final Pattern LOCAL_SECOND = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}$");
    private static final char LIKE_ESCAPE = '\\';

    private static final String[] CSV_HEADER = {
            "예약번호", "유형", "고객명", "연락처", "제목", "희망일시", "상태", "담당자", "금액", "메모", "등록일시"};

    private static final List<String> STATUS_KEYS = List.of("RECEIVED", "CONFIRMED", "DONE", "CANCELED");

    private final ReservationRepository repository;

    public ReservationService(ReservationRepository repository) {
        this.repository = repository;
    }

    // ── 조회 ────────────────────────────────────────────────────────────────

    public PageResponse<ReservationResponse> list(ReservationQuery query) {
        PageRequest pageRequest = PageRequest.of(query.getPage(), query.getSize(), sortOf(query.getSort()));
        Page<Reservation> page = repository.findAll(filterSpec(query), pageRequest);
        int totalPages = Math.max(1, page.getTotalPages());
        List<ReservationResponse> content = page.getContent().stream().map(ReservationResponse::from).toList();
        return new PageResponse<>(content, query.getPage(), query.getSize(), page.getTotalElements(), totalPages,
                query.getPage() == 0, query.getPage() >= totalPages - 1);
    }

    public ReservationResponse get(Long id) {
        return ReservationResponse.from(find(id));
    }

    /**
     * 대시보드 요약.
     * 최근 7일 신규는 현재 날짜가 아니라 데이터의 최신 등록일(anchor)을 기준일로 계산한다 — 시드·데모가 언제 열어도 같은 숫자가 나온다.
     */
    public DashboardSummaryResponse summary() {
        List<Reservation> all = repository.findAll();
        long total = all.size();
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (String key : STATUS_KEYS) {
            byStatus.put(key, 0L);
        }
        OffsetDateTime anchor = null;
        for (Reservation r : all) {
            byStatus.merge(r.getStatus().name(), 1L, Long::sum);
            if (anchor == null || r.getCreatedAt().isAfter(anchor)) {
                anchor = r.getCreatedAt();
            }
        }
        long recent7Days = 0;
        if (anchor != null) {
            LocalDate anchorDate = anchor.atZoneSameInstant(KST).toLocalDate();
            OffsetDateTime from = anchorDate.minusDays(6).atStartOfDay(KST).toOffsetDateTime();
            OffsetDateTime to = anchorDate.plusDays(1).atStartOfDay(KST).toOffsetDateTime();
            for (Reservation r : all) {
                OffsetDateTime created = r.getCreatedAt();
                if (!created.isBefore(from) && created.isBefore(to)) {
                    recent7Days++;
                }
            }
        }
        long canceled = byStatus.getOrDefault(ReservationStatus.CANCELED.name(), 0L);
        long active = total - canceled;
        long done = byStatus.getOrDefault(ReservationStatus.DONE.name(), 0L);
        double doneRate = active > 0 ? Math.round((done * 1000.0) / active) / 10.0 : 0.0;
        return new DashboardSummaryResponse(total, recent7Days, byStatus.get(ReservationStatus.CONFIRMED.name()),
                doneRate, byStatus);
    }

    // ── 등록 ────────────────────────────────────────────────────────────────

    @Transactional
    public ReservationResponse create(ReservationRequest request) {
        Validated v = validate(request);
        String slot = activeSlot(v.phoneDigits, v.desiredAt);
        repository.findByActiveSlot(slot).ifPresent(existing -> {
            throw duplicate(existing.getReservationNo());
        });

        OffsetDateTime now = nowSeconds();
        Reservation entity = new Reservation();
        apply(entity, v);
        entity.setStatus(v.status);
        entity.setActiveSlot(slot);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setMemo(v.memo);

        // 시퀀스 id 가 배정된 뒤 @PrePersist 가 예약번호(R-{연도}-{id})를 채우고 INSERT 한다.
        try {
            repository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException e) {
            // 선조회와 INSERT 사이에 다른 요청이 같은 activeSlot 을 먼저 커밋한 경쟁 조건.
            throw duplicateRace();
        }
        return ReservationResponse.from(entity);
    }

    // ── 전체 수정 ───────────────────────────────────────────────────────────

    @Transactional
    public ReservationResponse update(Long id, ReservationRequest request) {
        Reservation entity = find(id);
        Validated v = validate(request);
        String slot = activeSlot(v.phoneDigits, v.desiredAt);
        repository.findByActiveSlot(slot)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw duplicate(other.getReservationNo());
                });

        apply(entity, v);
        entity.setStatus(v.status);
        entity.setActiveSlot(slot);
        entity.setMemo(v.memo);
        entity.setUpdatedAt(nowSeconds());
        try {
            repository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException e) {
            throw duplicateRace();
        }
        return ReservationResponse.from(entity);
    }

    // ── 상태 변경 ───────────────────────────────────────────────────────────

    @Transactional
    public ReservationResponse changeStatus(Long id, String rawStatus) {
        Reservation entity = find(id);
        ReservationStatus next = parseStatus(rawStatus);
        if (next == null) {
            String rejected = rawStatus == null ? "" : rawStatus;
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER",
                    "상태 값이 올바르지 않습니다. (" + rejected + ")",
                    List.of(new FieldErrorItem("status", rejected, "RECEIVED · CONFIRMED · DONE · CANCELED 중 하나여야 합니다.")));
        }

        if (next == ReservationStatus.CANCELED) {
            entity.setActiveSlot(null); // 취소된 건은 같은 연락처·시간의 재접수를 막지 않는다.
        } else {
            String slot = activeSlot(entity.getPhoneDigits(), entity.getDesiredAt());
            repository.findByActiveSlot(slot)
                    .filter(other -> !other.getId().equals(id))
                    .ifPresent(other -> {
                        throw duplicate(other.getReservationNo());
                    });
            entity.setActiveSlot(slot);
        }
        entity.setStatus(next);
        entity.setUpdatedAt(nowSeconds());
        try {
            repository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException e) {
            throw duplicateRace();
        }
        return ReservationResponse.from(entity);
    }

    // ── 삭제 ────────────────────────────────────────────────────────────────

    @Transactional
    public void delete(Long id) {
        Reservation entity = find(id);
        repository.delete(entity);
        repository.flush();
    }

    // ── CSV 내보내기 ─────────────────────────────────────────────────────────

    /**
     * 목록과 같은 필터·정렬을 적용한 전체 결과를 CSV 로 스트리밍한다.
     * UTF-8 BOM(EF BB BF)으로 시작 — 엑셀이 CP949 대신 UTF-8 로 읽어 한글이 깨지지 않는다.
     */
    public void exportCsv(ReservationQuery query, OutputStream out) {
        List<Reservation> rows = repository.findAll(filterSpec(query), sortOf(query.getSort()));
        try {
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
            writer.write('\uFEFF');
            writer.write(String.join(",", CSV_HEADER));
            writer.write("\r\n");
            for (Reservation r : rows) {
                writer.write(csvLine(r));
                writer.write("\r\n");
            }
            writer.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String csvLine(Reservation r) {
        return String.join(",",
                csvCell(r.getReservationNo()),
                csvCell(r.getType().getLabel()),
                csvCell(r.getCustomerName()),
                csvCell(r.getPhone()),
                csvCell(r.getTitle()),
                csvCell(formatCsvDateTime(r.getDesiredAt())),
                csvCell(r.getStatus().getLabel()),
                csvCell(r.getAssignee() == null ? "" : r.getAssignee()),
                csvCell(String.valueOf(r.getAmount())),
                csvCell(r.getMemo() == null ? "" : r.getMemo()),
                csvCell(formatCsvDateTime(r.getCreatedAt())));
    }

    /**
     * CSV 셀 하나.
     * 수식 인젝션 방어: 셀이 = + - @ 탭 CR 로 시작하면 앞에 작은따옴표(')를 붙여 엑셀이 수식으로 계산하지 않게 한다.
     * 그 뒤 쉼표·따옴표·줄바꿈이 있으면 RFC 4180 방식으로 감싸고 따옴표를 두 번 찍는다.
     */
    static String csvCell(String value) {
        String text = value == null ? "" : value;
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    private static String formatCsvDateTime(OffsetDateTime value) {
        return value == null ? "" : value.atZoneSameInstant(KST).format(CSV_DATETIME);
    }

    // ── 내부 도우미 ─────────────────────────────────────────────────────────

    private Reservation find(Long id) {
        return repository.findById(id).orElseThrow(() -> notFound(id));
    }

    private static ApiException notFound(Long id) {
        return new ApiException(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND",
                "이미 삭제된 항목입니다. (id: " + id + ")", List.of());
    }

    private static ApiException duplicate(String reservationNo) {
        String suffix = reservationNo == null ? "" : " (" + reservationNo + ")";
        return new ApiException(HttpStatus.CONFLICT, "DUPLICATE_RESERVATION",
                "같은 연락처·같은 시간에 이미 접수된 예약이 있습니다." + suffix, List.of());
    }

    private static ApiException duplicateRace() {
        return duplicate(null);
    }

    private static ReservationStatus parseStatus(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return ReservationStatus.valueOf(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static ReservationType parseType(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return ReservationType.valueOf(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static OffsetDateTime nowSeconds() {
        return OffsetDateTime.now(KST).truncatedTo(ChronoUnit.SECONDS);
    }

    /** 취소가 아닌 행에만 저장하는 유니크 키: 연락처 숫자|KST 분. */
    static String activeSlot(String phoneDigits, OffsetDateTime desiredAt) {
        return phoneDigits + "|" + desiredAt.atZoneSameInstant(KST).format(MINUTE_KEY);
    }

    /**
     * 요청 검증 — 실패 항목을 모두 모아 422 VALIDATION_ERROR 봉투로 던진다.
     * (형식·길이·범위 같은 Bean Validation 제약은 컨트롤러의 @Valid 가 먼저 같은 봉투로 처리한다.)
     */
    private Validated validate(ReservationRequest request) {
        List<FieldErrorItem> errors = new ArrayList<>();

        ReservationType type = parseType(request.getType());
        if (type == null) {
            errors.add(new FieldErrorItem("type", nullToEmpty(request.getType()), "유형을 선택해 주세요."));
        }

        ReservationStatus status = ReservationStatus.RECEIVED;
        if (StringUtils.hasText(request.getStatus())) {
            ReservationStatus parsed = parseStatus(request.getStatus());
            if (parsed == null) {
                errors.add(new FieldErrorItem("status", request.getStatus(), "상태를 선택해 주세요."));
            } else {
                status = parsed;
            }
        }

        OffsetDateTime desiredAt = parseDesiredAt(request.getDesiredAt());
        if (!StringUtils.hasText(request.getDesiredAt())) {
            errors.add(new FieldErrorItem("desiredAt", nullToEmpty(request.getDesiredAt()), "희망 일시를 입력해 주세요."));
        } else if (desiredAt == null) {
            errors.add(new FieldErrorItem("desiredAt", request.getDesiredAt(), "희망 일시 형식이 올바르지 않습니다."));
        } else {
            boolean allowPast = status == ReservationStatus.DONE || status == ReservationStatus.CANCELED;
            OffsetDateTime todayStart = LocalDate.now(KST).atStartOfDay(KST).toOffsetDateTime();
            if (!allowPast && desiredAt.isBefore(todayStart)) {
                errors.add(new FieldErrorItem("desiredAt", request.getDesiredAt(), "희망 일시는 오늘 00:00 이후로 지정해 주세요."));
            }
        }

        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", "입력값을 확인해 주세요.", errors);
        }
        if (type == null || desiredAt == null) {
            // 위에서 예외가 발생해야 하지만, 방어적으로 한 번 더 막는다.
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", "입력값을 확인해 주세요.", List.of());
        }

        String phone = nullToEmpty(request.getPhone()).trim();
        Validated v = new Validated();
        v.type = type;
        v.status = status;
        v.desiredAt = desiredAt.atZoneSameInstant(KST).toOffsetDateTime();
        v.customerName = nullToEmpty(request.getCustomerName()).trim();
        v.phone = phone;
        v.phoneDigits = phone.replaceAll("\\D", "");
        v.title = nullToEmpty(request.getTitle()).trim();
        v.assignee = nullToEmpty(request.getAssignee()).trim();
        v.memo = request.getMemo() == null ? "" : request.getMemo();
        v.amount = request.getAmount() == null ? 0L : request.getAmount();
        return v;
    }

    private static void apply(Reservation entity, Validated v) {
        entity.setType(v.type);
        entity.setCustomerName(v.customerName);
        entity.setPhone(v.phone);
        entity.setPhoneDigits(v.phoneDigits);
        entity.setTitle(v.title);
        entity.setDesiredAt(v.desiredAt);
        entity.setAssignee(v.assignee);
        entity.setAmount(v.amount);
    }

    /**
     * 희망일시 문자열을 KST(+09:00) OffsetDateTime 으로 해석한다.
     * 허용: 2026-12-30T10:00:00+09:00 · 2026-12-30T10:00Z · 2026-12-30T10:00(KST) · 2026-12-30T10:00:00(KST)
     */
    static OffsetDateTime parseDesiredAt(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            if (LOCAL_MINUTE.matcher(s).matches()) {
                return LocalDateTime.parse(s, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")).atOffset(KST_OFFSET);
            }
            if (LOCAL_SECOND.matcher(s).matches()) {
                return LocalDateTime.parse(s, DateTimeFormatter.ISO_LOCAL_DATE_TIME).atOffset(KST_OFFSET);
            }
            return OffsetDateTime.parse(s).withOffsetSameInstant(KST_OFFSET);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** 정렬 키,방향 → Spring Data Sort. 동일 값이면 id 내림차순(정적 데모와 같은 순서). */
    private static Sort sortOf(String sort) {
        String key = sort == null ? ReservationQuery.SORT_CREATED_DESC : sort;
        return switch (key) {
            case ReservationQuery.SORT_DESIRED_ASC -> Sort.by(Sort.Order.asc("desiredAt"), Sort.Order.desc("id"));
            case ReservationQuery.SORT_AMOUNT_DESC -> Sort.by(Sort.Order.desc("amount"), Sort.Order.desc("id"));
            default -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
        };
    }

    /** 검색어·상태·유형·기간 → JPA Specification. */
    private static Specification<Reservation> filterSpec(ReservationQuery query) {
        return (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (StringUtils.hasText(query.getQ())) {
                String raw = query.getQ().trim();
                String pattern = "%" + escapeLike(raw.toLowerCase(Locale.ROOT)) + "%";
                Predicate text = cb.or(
                        cb.like(cb.lower(root.get("customerName")), pattern, LIKE_ESCAPE),
                        cb.like(cb.lower(root.get("title")), pattern, LIKE_ESCAPE),
                        cb.like(cb.lower(root.get("reservationNo")), pattern, LIKE_ESCAPE),
                        cb.like(cb.lower(root.get("phone")), pattern, LIKE_ESCAPE),
                        cb.like(cb.lower(cb.coalesce(root.<String>get("memo"), "")), pattern, LIKE_ESCAPE));
                String digits = raw.replaceAll("\\D", "");
                if (digits.length() >= 4) {
                    String digitPattern = "%" + digits + "%";
                    Predicate byDigits = cb.or(
                            cb.like(root.<String>get("phoneDigits"), digitPattern, LIKE_ESCAPE),
                            cb.like(cb.function("replace", String.class, root.get("reservationNo"),
                                    cb.literal("-"), cb.literal("")), digitPattern, LIKE_ESCAPE));
                    text = cb.or(text, byDigits);
                }
                predicates.add(text);
            }
            if (!query.getStatuses().isEmpty()) {
                predicates.add(root.get("status").in(query.getStatuses()));
            }
            if (query.getType() != null) {
                predicates.add(cb.equal(root.get("type"), query.getType()));
            }
            if (query.getFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<OffsetDateTime>get("desiredAt"), startOfDay(query.getFrom())));
            }
            if (query.getTo() != null) {
                predicates.add(cb.lessThan(root.<OffsetDateTime>get("desiredAt"), startOfNextDay(query.getTo())));
            }
            if (query.getCreatedFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<OffsetDateTime>get("createdAt"), startOfDay(query.getCreatedFrom())));
            }
            if (query.getCreatedTo() != null) {
                predicates.add(cb.lessThan(root.<OffsetDateTime>get("createdAt"), startOfNextDay(query.getCreatedTo())));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private static OffsetDateTime startOfDay(LocalDate date) {
        return date.atStartOfDay(KST).toOffsetDateTime();
    }

    private static OffsetDateTime startOfNextDay(LocalDate date) {
        return date.plusDays(1).atStartOfDay(KST).toOffsetDateTime();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 검증을 통과해 정규화된 입력값. */
    private static final class Validated {
        ReservationType type;
        ReservationStatus status;
        OffsetDateTime desiredAt;
        String customerName;
        String phone;
        String phoneDigits;
        String title;
        String assignee;
        String memo;
        long amount;
    }
}
