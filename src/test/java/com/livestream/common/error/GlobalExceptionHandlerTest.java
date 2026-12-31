package com.livestream.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

import com.livestream.common.security.SecurityConfig;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@WebMvcTest(controllers = GlobalExceptionHandlerTest.ErrorController.class)
@Import({SecurityConfig.class, GlobalExceptionHandlerTest.ErrorController.class})
@WithMockUser
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private static final String VALID_BODY = """
            {"email": "a@example.com", "tags": ["게임"], "start": 1, "end": 2}""";

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @EnumSource(SampleErrorCode.class)
    @DisplayName("기능 코드가 던진 오류는 상태, 문구, 코드가 같은 모양으로 나간다")
    void businessException(SampleErrorCode errorCode) throws Exception {
        expectProblem(mockMvc.perform(get("/test/business/" + errorCode)),
                errorCode.status(), errorCode.name(), errorCode.message())
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    @DisplayName("예상하지 못한 오류는 500이고, 자세한 내용은 응답이 아니라 로그에만 남는다")
    void unexpectedException(CapturedOutput output) throws Exception {
        String body = expectProblem(mockMvc.perform(get("/test/unexpected")), CommonErrorCode.INTERNAL_ERROR)
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("secret-table", "Exception", "com.livestream", "trace");
        assertThat(output).contains("secret-table", "IllegalStateException");
    }

    @Test
    @DisplayName("다른 예외 때문에 생긴 서버 오류는 원인이 응답이 아니라 로그에만 남는다")
    void businessExceptionWithCause(CapturedOutput output) throws Exception {
        String body = expectProblem(mockMvc.perform(get("/test/external-failure")), CommonErrorCode.INTERNAL_ERROR)
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("연결 시간 초과");
        assertThat(output).contains("연결 시간 초과");
    }

    @Test
    @DisplayName("입력 검증 오류는 어떤 항목이 왜 틀렸는지 함께 나간다")
    void invalidBody() throws Exception {
        expectProblem(postBody("""
                {"email": "abc", "tags": ["게임", "열 글자를 훌쩍 넘는 태그"], "start": 1, "end": 2}"""),
                CommonErrorCode.INVALID_INPUT)
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field == 'email')].message").value("이메일 형식이 아닙니다."))
                .andExpect(jsonPath("$.errors[?(@.field == 'tags[1]')].message").value("태그는 10자 이하여야 합니다."));
    }

    @Test
    @DisplayName("여러 값을 함께 봐야 하는 오류는 field 없이 나간다")
    void invalidObject() throws Exception {
        expectProblem(mockMvc.perform(get("/test/range?start=5&end=1")), CommonErrorCode.INVALID_INPUT)
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].message").value("시작은 끝보다 클 수 없습니다."))
                .andExpect(jsonPath("$.errors[0].field").doesNotExist());
    }

    @Test
    @DisplayName("문구를 따로 적지 않은 검증도 브라우저 언어와 상관없이 한국어로 나간다")
    void defaultMessageIsKorean() throws Exception {
        expectProblem(mockMvc.perform(post("/test/body").header("Accept-Language", "en-US")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("a@example.com", " "))),
                CommonErrorCode.INVALID_INPUT)
                .andExpect(jsonPath("$.errors[?(@.message == '공백일 수 없습니다')]").exists());
    }

    @Test
    @DisplayName("주소의 값이 틀리면 그 이름과 이유가 나간다")
    void invalidParameter() throws Exception {
        expectInputError("/test/page?size=1000", "size", "100 이하여야 합니다");
        expectInputError("/test/page", "size", "필수 값입니다.");
        expectInputError("/test/page?size=abc", "size", "형식이 올바르지 않습니다.");
        expectInputError("/test/range?start=abc&end=1", "start", "형식이 올바르지 않습니다.");
        expectInputError("/test/range?end=1", "start", "필수 값입니다.");
    }

    @Test
    @DisplayName("주소의 값이 깨져 톰캣이 읽지 못하면 500이 아니라 400이고, 오류 로그를 남기지 않는다")
    void brokenParameter(CapturedOutput output) throws Exception {
        expectProblem(mockMvc.perform(get("/test/broken-parameter")), CommonErrorCode.BAD_REQUEST);

        assertThat(output).doesNotContain("요청을 처리하지 못했습니다");
    }

    @Test
    @DisplayName("깨진 파일 업로드 요청은 500이 아니라 400이고, 크기 초과는 413이며, 원인은 경고 로그에 남는다")
    void brokenMultipart(CapturedOutput output) throws Exception {
        expectProblem(mockMvc.perform(get("/test/broken-multipart")), CommonErrorCode.BAD_REQUEST);
        expectProblem(mockMvc.perform(get("/test/too-large-upload")), CommonErrorCode.PAYLOAD_TOO_LARGE);

        assertThat(output).contains("디스크가 가득 참").doesNotContain("요청을 처리하지 못했습니다");
    }

    @Test
    @DisplayName("읽을 수 없는 JSON은 입력값 오류와 다른 코드로 나간다")
    void invalidJson() throws Exception {
        expectProblem(postBody("{"), CommonErrorCode.INVALID_JSON);
        expectProblem(postBody(VALID_BODY.replace("1", "\"abc\"")), CommonErrorCode.INVALID_JSON);
    }

    @Test
    @DisplayName("Spring이 내는 오류도 같은 모양으로 나간다")
    void springException() throws Exception {
        expectProblem(mockMvc.perform(get("/test/no-such-address")), CommonErrorCode.NOT_FOUND);
        expectProblem(mockMvc.perform(post("/test/page")), CommonErrorCode.METHOD_NOT_ALLOWED)
                .andExpect(header().string("Allow", "GET"));
        expectProblem(mockMvc.perform(post("/test/body").contentType(MediaType.TEXT_PLAIN).content("abc")),
                CommonErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    @Test
    @DisplayName("깨진 폼 본문을 PUT으로 보내도 필터에서 500이 되지 않고 같은 모양으로 나간다")
    void brokenFormBody() throws Exception {
        expectProblem(mockMvc.perform(put("/test/body")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("a=%zz")),
                CommonErrorCode.METHOD_NOT_ALLOWED);
    }

    private ResultActions postBody(String body) throws Exception {
        return mockMvc.perform(post("/test/body").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void expectInputError(String url, String field, String message) throws Exception {
        expectProblem(mockMvc.perform(get(url)), CommonErrorCode.INVALID_INPUT)
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].message").value(message));
    }

    private ResultActions expectProblem(ResultActions result, ErrorCode errorCode) throws Exception {
        return expectProblem(result, errorCode.status(), errorCode.name(), errorCode.message());
    }

    private ResultActions expectProblem(ResultActions result, HttpStatus status, String code, String detail)
            throws Exception {
        return result
                .andExpect(status().is(status.value()))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value(status.getReasonPhrase()))
                .andExpect(jsonPath("$.status").value(status.value()))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(jsonPath("$.code").value(code));
    }

    /** 기능별 오류 코드의 예 */
    enum SampleErrorCode implements ErrorCode {

        SAMPLE_INVALID(HttpStatus.BAD_REQUEST),
        SAMPLE_NOT_OWNER(HttpStatus.FORBIDDEN),
        SAMPLE_NOT_FOUND(HttpStatus.NOT_FOUND),
        SAMPLE_DUPLICATED(HttpStatus.CONFLICT),
        SAMPLE_TOO_MANY(HttpStatus.TOO_MANY_REQUESTS);

        private final HttpStatus status;

        SampleErrorCode(HttpStatus status) {
            this.status = status;
        }

        @Override
        public HttpStatus status() {
            return status;
        }

        @Override
        public String message() {
            return "안내 문구 " + name();
        }

    }

    record Body(
            @NotBlank @Email(message = "이메일 형식이 아닙니다.") String email,
            List<@Size(max = 10, message = "태그는 10자 이하여야 합니다.") String> tags,
            int start,
            int end
    ) {
    }

    @ValidRange
    record Range(int start, int end) {
    }

    @Constraint(validatedBy = RangeValidator.class)
    @Retention(RetentionPolicy.RUNTIME)
    @interface ValidRange {

        String message() default "시작은 끝보다 클 수 없습니다.";

        Class<?>[] groups() default {};

        Class<? extends Payload>[] payload() default {};

    }

    static class RangeValidator implements ConstraintValidator<ValidRange, Range> {

        @Override
        public boolean isValid(Range range, ConstraintValidatorContext context) {
            return range.start() <= range.end();
        }

    }

    /** 일부러 오류를 내는 시험용 API */
    @RestController
    static class ErrorController {

        @GetMapping("/test/business/{errorCode}")
        void business(@PathVariable SampleErrorCode errorCode) {
            throw new BusinessException(errorCode);
        }

        @GetMapping("/test/unexpected")
        void unexpected() {
            throw new IllegalStateException("secret-table을 읽지 못함");
        }

        @GetMapping("/test/external-failure")
        void externalFailure() {
            throw new BusinessException(CommonErrorCode.INTERNAL_ERROR, new IOException("연결 시간 초과"));
        }

        /** 시험용 요청은 톰캣을 거치지 않으므로, 톰캣이 던지는 예외를 직접 던진다 */
        @GetMapping("/test/broken-parameter")
        void brokenParameter() {
            throw new InvalidParameterException("깨진 값");
        }

        @GetMapping("/test/broken-multipart")
        void brokenMultipart() {
            throw new MultipartException("깨진 요청", new IOException("디스크가 가득 참"));
        }

        @GetMapping("/test/too-large-upload")
        void tooLargeUpload() {
            throw new MaxUploadSizeExceededException(1);
        }

        @PostMapping("/test/body")
        void body(@Valid @RequestBody Body body) {
        }

        @GetMapping("/test/range")
        void range(@Valid @ModelAttribute Range range) {
        }

        @GetMapping("/test/page")
        void page(@RequestParam @Max(100) int size) {
        }

    }

}
