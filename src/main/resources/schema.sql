-- Ops Demo — 문의·예약 통합 관리자 (H2, schema.sql)
-- spring.sql.init 이 애플리케이션 기동 시 1회 실행한다. 모든 데이터는 가상이다.

DROP TABLE IF EXISTS reservation;
DROP SEQUENCE IF EXISTS reservation_seq;

-- 시드 52건(1042~1093) 다음 번호부터 새 예약 id 를 발급한다.
CREATE SEQUENCE reservation_seq START WITH 1094 INCREMENT BY 1;

CREATE TABLE reservation (
    id              BIGINT                   NOT NULL,
    reservation_no  VARCHAR(20)              NOT NULL,
    type            VARCHAR(20)              NOT NULL,
    customer_name   VARCHAR(30)              NOT NULL,
    phone           VARCHAR(20)              NOT NULL,
    phone_digits    VARCHAR(11)              NOT NULL,
    title           VARCHAR(80)              NOT NULL,
    desired_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    status          VARCHAR(20)              NOT NULL,
    assignee        VARCHAR(20),
    amount          BIGINT                   NOT NULL DEFAULT 0,
    memo            VARCHAR(300),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    active_slot     VARCHAR(32),
    version         BIGINT                   NOT NULL DEFAULT 0,
    CONSTRAINT pk_reservation PRIMARY KEY (id),
    CONSTRAINT uk_reservation_no UNIQUE (reservation_no),
    -- 같은 연락처 + 같은 희망일시(분)에 취소가 아닌 건은 1건만: 취소 행은 NULL 이라 제약에 걸리지 않는다.
    CONSTRAINT uk_reservation_active_slot UNIQUE (active_slot),
    CONSTRAINT ck_reservation_status CHECK (status IN ('RECEIVED', 'CONFIRMED', 'DONE', 'CANCELED')),
    CONSTRAINT ck_reservation_type CHECK (type IN ('INQUIRY', 'RESERVATION', 'AS'))
);

CREATE INDEX idx_reservation_created_at ON reservation (created_at);
CREATE INDEX idx_reservation_desired_at ON reservation (desired_at);
CREATE INDEX idx_reservation_status ON reservation (status);
CREATE INDEX idx_reservation_phone_digits ON reservation (phone_digits);
