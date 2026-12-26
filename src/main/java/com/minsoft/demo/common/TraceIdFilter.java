package com.minsoft.demo.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * 요청마다 traceId 를 만들어 MDC("traceId") 와 응답 헤더 X-Trace-Id 에 심는다.
 * 오류 봉투(ErrorResponse.traceId)와 서버 로그가 같은 값으로 엮여, 사용자가 본 오류를 로그에서 바로 찾을 수 있다.
 *
 * <p>서블릿 스레드는 재사용되므로 MDC.remove 를 반드시 finally 에서 실행한다(스레드 풀 누수 방지).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String TRACE_ID_HEADER = "X-Trace-Id";
    public static final String MDC_KEY = "traceId";

    /** 클라이언트가 넘긴 값은 8~32자 hex 일 때만 그대로 이어받는다(로그 인젝션·헤더 오염 방지). */
    private static final Pattern ACCEPTED = Pattern.compile("^[0-9a-fA-F]{8,32}$");
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String traceId = resolveTraceId(request.getHeader(TRACE_ID_HEADER));
        MDC.put(MDC_KEY, traceId);
        response.setHeader(TRACE_ID_HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    private static String resolveTraceId(String incoming) {
        if (incoming != null && ACCEPTED.matcher(incoming).matches()) {
            return incoming;
        }
        return generate();
    }

    /** 8자리 소문자 hex — 정적 데모의 traceId 예시(b7e1c0d2)와 같은 형식. */
    public static String generate() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        char[] out = new char[8];
        for (int i = 0; i < out.length; i++) {
            out[i] = HEX[random.nextInt(HEX.length)];
        }
        return new String(out);
    }

    /** 현재 요청의 traceId. 필터 밖(비동기 스레드 등)에서 부르면 새로 만든다. */
    public static String currentTraceId() {
        String traceId = MDC.get(MDC_KEY);
        return traceId != null ? traceId : generate();
    }
}
