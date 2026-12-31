package com.livestream.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.livestream.common.error.CommonErrorCode;

import jakarta.servlet.DispatcherType;

@WebMvcTest(controllers = SecurityConfigTest.TestController.class)
@ExtendWith(OutputCaptureExtension.class)
@Import({SecurityConfig.class, SecurityConfigTest.TestController.class, SecurityConfigTest.TestRules.class})
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    @DisplayName("공개로 연 요청은 로그인 없이 통과한다")
    void publicRequest() throws Exception {
        mockMvc.perform(get("/test/public")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("공개로 적지 않은 요청은 로그인하지 않으면 401이고, 없는 주소도 같다")
    void anonymous() throws Exception {
        expectProblem(mockMvc.perform(get("/test/member")), CommonErrorCode.UNAUTHORIZED)
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        expectProblem(mockMvc.perform(get("/test/no-such-address")), CommonErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("로그인하면 통과하고, 없는 주소는 404다")
    void loggedIn() throws Exception {
        mockMvc.perform(get("/test/member").with(user("member"))).andExpect(status().isOk());
        expectProblem(mockMvc.perform(get("/test/no-such-address").with(user("member"))), CommonErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("권한이 없으면 보안 필터에서 막히든 기능 코드에서 막히든 403이다")
    void forbidden() throws Exception {
        expectProblem(mockMvc.perform(get("/test/admin").with(user("member"))), CommonErrorCode.FORBIDDEN);
        expectProblem(mockMvc.perform(get("/test/denied").with(user("member"))), CommonErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("오류 본문을 쓰지 못하는 요청도 막힌 채로 401이 나간다")
    void unreadableAccept() throws Exception {
        mockMvc.perform(get("/test/member").header("Accept", "garbage")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("보안 방화벽이 거절한 요청은 500이 아니라 400이고, 오류 로그를 남기지 않는다")
    void rejectedByFirewall(CapturedOutput output) throws Exception {
        expectProblem(mockMvc.perform(get("/test/public/header").header("X-Name", "\u0095")),
                CommonErrorCode.BAD_REQUEST);

        assertThat(output).doesNotContain("요청을 처리하지 못했습니다");
    }

    @Test
    @DisplayName("로그인을 확인하다 난 서버 문제는 401이 아니라 500이고, 원인이 로그에 남는다")
    void authenticationServiceFailure(CapturedOutput output) throws Exception {
        expectProblem(mockMvc.perform(get("/test/public/login-failure")), CommonErrorCode.INTERNAL_ERROR);

        assertThat(output).contains("DB 연결 끊김");
    }

    @Test
    @DisplayName("이미 검사를 거친 비동기 요청의 뒷부분은 다시 막지 않는다")
    void asyncDispatch() throws Exception {
        mockMvc.perform(get("/test/member").with(request -> {
            request.setDispatcherType(DispatcherType.ASYNC);
            return request;
        })).andExpect(status().isOk());
    }

    @Test
    @DisplayName("CSRF 토큰 없이 POST할 수 있고, 서버 세션을 만들지 않는다")
    void statelessWithoutCsrf() throws Exception {
        mockMvc.perform(post("/test/member").with(user("member"))).andExpect(status().isOk());

        MvcResult blocked = mockMvc.perform(get("/test/member")).andReturn();
        assertThat(blocked.getRequest().getSession(false)).isNull();
    }

    @Test
    @DisplayName("비밀번호는 BCrypt로 바뀌고, 원래 값으로만 확인된다")
    void passwordEncoder() {
        String encoded = passwordEncoder.encode("password1");

        assertThat(encoded).startsWith("$2").doesNotContain("password1");
        assertThat(passwordEncoder.matches("password1", encoded)).isTrue();
        assertThat(passwordEncoder.matches("password2", encoded)).isFalse();
    }

    private ResultActions expectProblem(ResultActions result, CommonErrorCode errorCode) throws Exception {
        return result
                .andExpect(status().is(errorCode.status().value()))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(errorCode.message()))
                .andExpect(jsonPath("$.code").value(errorCode.name()));
    }

    /** 실제 설정에 시험용 주소의 규칙만 더한다 */
    @TestConfiguration(proxyBeanMethods = false)
    static class TestRules {

        @Bean
        Customizer<HttpSecurity> testRules() {
            return http -> http.authorizeHttpRequests(requests -> requests
                    .requestMatchers("/test/public/**").permitAll()
                    .requestMatchers("/test/admin").hasRole("ADMIN"));
        }

    }

    @RestController
    static class TestController {

        @GetMapping({"/test/public", "/test/member", "/test/admin"})
        void read() {
        }

        @PostMapping("/test/member")
        void write() {
        }

        @GetMapping("/test/public/header")
        void header(@RequestHeader("X-Name") String name) {
        }

        @GetMapping("/test/public/login-failure")
        void loginFailure() {
            throw new InternalAuthenticationServiceException("DB 연결 끊김");
        }

        @GetMapping("/test/denied")
        void denied() {
            throw new AccessDeniedException("소유자가 아님");
        }

    }

}
