package com.livestream.common.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

import jakarta.servlet.DispatcherType;

/** 누가 어떤 요청을 할 수 있는지 정한다. 여기에 공개로 적지 않은 요청은 모두 로그인이 필요하다. */
@Configuration(proxyBeanMethods = false)
@Import(SecurityErrorHandler.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityErrorHandler errorHandler) {
        return http
                // 로그인 정보를 헤더의 토큰으로 받아 브라우저가 자동으로 보내지 않는다.
                // 쿠키를 쓰는 재발급·로그아웃은 쿠키의 SameSite=Strict로 막는다.
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        // 이미 검사를 거친 요청의 뒷부분이다. 막으면 오류 응답(400, 500 등)이나 비동기 응답이 401로 바뀐다
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC).permitAll()
                        // 공개 요청은 기능을 만들 때 이 줄 위에 하나씩 추가한다
                        .anyRequest().authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler))
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

}
