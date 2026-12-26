package com.minsoft.demo.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * springdoc-openapi 문서 메타데이터 — 정적 데모의 openapi.json(OpenAPI 3.0.1)과 같은 제목·버전.
 * 생성 문서: /v3/api-docs · UI: /swagger-ui.html
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI opsDemoOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Ops Demo API — 문의·예약 통합 관리자")
                .version("v1.0")
                .description("문의·예약 통합 관리자 데모의 REST 계약(OpenAPI 3.0.1)을 구현한 Spring Boot API. "
                        + "검색·필터·페이징 목록, 등록·수정·상태 변경·삭제, CSV 내보내기, 대시보드 집계, "
                        + "그리고 모든 오류에 traceId 가 붙는 공통 오류 봉투.")
                .license(new License().name("MIT")));
    }
}
