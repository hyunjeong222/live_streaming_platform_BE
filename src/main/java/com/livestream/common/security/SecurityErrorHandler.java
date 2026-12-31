package com.livestream.common.security;

import java.io.IOException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** 보안 필터의 오류는 전역 예외 처리에 닿지 않으므로 직접 넘겨, 401과 403도 같은 모양으로 응답하게 한다. */
class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final HandlerExceptionResolver exceptionResolver;

    SecurityErrorHandler(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        respond(request, response, ex, HttpStatus.UNAUTHORIZED);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
            throws IOException {
        respond(request, response, ex, HttpStatus.FORBIDDEN);
    }

    private void respond(HttpServletRequest request, HttpServletResponse response, Exception ex, HttpStatus status)
            throws IOException {
        // 전역 예외 처리가 응답하지 못했는데 그냥 끝내면 막힌 요청이 200으로 나간다
        if (exceptionResolver.resolveException(request, response, null, ex) == null) {
            response.sendError(status.value());
        }
    }

}
