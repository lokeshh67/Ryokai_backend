package com.example.taskflow.security.config;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

/**
 * Renders 401 responses for requests rejected by the security chain (no/invalid
 * credentials reaching ExceptionTranslationFilter). Writes the same JSON shape as
 * JwtAuthenticationFilter#sendUnauthorizedResponse and GlobalExceptionHandler's
 * createErrorResponse: timestamp/status/error/code/message/path, with
 * correlationId only when present in the MDC.
 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final Logger log = LoggerFactory.getLogger(RestAuthenticationEntryPoint.class);

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException authException) throws IOException {
        String message = authException.getMessage() != null ? authException.getMessage() : "Authentication required";
        log.warn("Rejecting unauthenticated request: {} {} - {}", request.getMethod(), request.getRequestURI(),
                message);
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        String correlationId = MDC.get("correlationId");

        String jsonResponse = String.format(
                "{\"timestamp\":\"%s\",\"status\":401,\"error\":\"Unauthorized\",\"code\":\"INVALID_TOKEN\",\"message\":\"%s\",\"path\":\"%s\"%s}",
                LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                message,
                request.getRequestURI(),
                correlationId != null ? ",\"correlationId\":\"" + correlationId + "\"" : "");
        response.getWriter().write(jsonResponse);
    }
}
