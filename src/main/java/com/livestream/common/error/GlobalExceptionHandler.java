package com.livestream.common.error;

import java.util.List;
import java.util.stream.Stream;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import lombok.extern.slf4j.Slf4j;

/**
 * 모든 오류를 같은 모양(ProblemDetail + {@code code})으로 응답한다.
 * 예외 메시지에는 클래스 이름 같은 내부 정보가 섞일 수 있어, 응답에는 오류 코드에 적어 둔 문구만 쓴다.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String REQUIRED_MESSAGE = "필수 값입니다.";
    private static final String WRONG_TYPE_MESSAGE = "형식이 올바르지 않습니다.";

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<Object> handleBusinessException(BusinessException ex, WebRequest request) {
        ErrorCode errorCode = ex.getErrorCode();
        return respond(ex, errorCode, new HttpHeaders(), errorCode.status(), request);
    }

    /** 로그인하지 않은 요청. 보안 필터가 넘겨준다. */
    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<Object> handleAuthenticationException(AuthenticationException ex, WebRequest request) {
        ErrorCode errorCode = CommonErrorCode.UNAUTHORIZED;
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        return respond(ex, errorCode, headers, errorCode.status(), request);
    }

    /** 로그인을 확인하다 난 서버 문제(DB 장애 등). 로그인 실패로 보이지 않게 500으로 응답하고 로그를 남긴다. */
    @ExceptionHandler(AuthenticationServiceException.class)
    ResponseEntity<Object> handleAuthenticationServiceException(
            AuthenticationServiceException ex, WebRequest request) {
        return handleUnexpectedException(ex, request);
    }

    /** 로그인했지만 권한이 없는 요청 */
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> handleAccessDeniedException(AccessDeniedException ex, WebRequest request) {
        ErrorCode errorCode = CommonErrorCode.FORBIDDEN;
        return respond(ex, errorCode, new HttpHeaders(), errorCode.status(), request);
    }

    /** 보안 방화벽이 거절한 요청(값이나 헤더에 이상한 글자가 있음). 서버 잘못이 아니므로 400으로 응답한다. */
    @ExceptionHandler(RequestRejectedException.class)
    ResponseEntity<Object> handleRequestRejectedException(RequestRejectedException ex, WebRequest request) {
        ErrorCode errorCode = CommonErrorCode.BAD_REQUEST;
        return respond(ex, errorCode, new HttpHeaders(), errorCode.status(), request);
    }

    /** 주소나 폼의 값이 깨져 톰캣이 읽지 못한 경우. 서버 잘못이 아니므로 톰캣이 정한 상태로 응답한다. */
    @ExceptionHandler(InvalidParameterException.class)
    ResponseEntity<Object> handleInvalidParameter(InvalidParameterException ex, WebRequest request) {
        HttpStatusCode status = HttpStatusCode.valueOf(ex.getErrorCode());
        return respond(ex, toErrorCode(status), new HttpHeaders(), status, request);
    }

    /** 파일 업로드 형식의 요청이 깨져 읽지 못한 경우. 서버 잘못이 아니므로 400으로 응답한다. */
    @ExceptionHandler(MultipartException.class)
    ResponseEntity<Object> handleMultipartException(MultipartException ex, WebRequest request) {
        ErrorCode errorCode = CommonErrorCode.BAD_REQUEST;
        // 디스크가 가득 찬 것 같은 서버 문제도 같은 예외로 오므로 원인을 남긴다
        log.warn("파일 업로드 요청을 읽지 못했습니다: {}", ex.getMostSpecificCause().toString());
        return respond(ex, errorCode, new HttpHeaders(), errorCode.status(), request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpectedException(Exception ex, WebRequest request) {
        ErrorCode errorCode = CommonErrorCode.INTERNAL_ERROR;
        return respond(ex, errorCode, new HttpHeaders(), errorCode.status(), request);
    }

    /** 요청 본문이나 폼 객체의 검증 실패 */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<InputError> errors = ex.getBindingResult().getAllErrors().stream()
                .map(this::toInputError)
                .toList();
        return respondInvalidInput(ex, errors, headers, status, request);
    }

    /** 주소의 값처럼 메서드 인자에 바로 붙인 검증의 실패 */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // 반환값 검증 실패는 사용자 입력이 아니라 서버 코드의 잘못이다
        if (ex.isForReturnValue()) {
            return handleExceptionInternal(ex, null, headers, status, request);
        }
        List<InputError> errors = Stream.concat(
                ex.getParameterValidationResults().stream().flatMap(this::toInputErrors),
                ex.getCrossParameterValidationResults().stream()
                        .map(error -> new InputError(null, error.getDefaultMessage()))
        ).toList();
        return respondInvalidInput(ex, errors, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(
            MissingServletRequestParameterException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<InputError> errors = List.of(new InputError(ex.getParameterName(), REQUIRED_MESSAGE));
        return respondInvalidInput(ex, errors, headers, status, request);
    }

    /** 숫자 자리에 글자가 온 것처럼 주소의 값을 바꾸지 못한 경우 */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String field = ex instanceof MethodArgumentTypeMismatchException mismatch
                ? mismatch.getName()
                : ex.getPropertyName();
        List<InputError> errors = List.of(new InputError(field, WRONG_TYPE_MESSAGE));
        return respondInvalidInput(ex, errors, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respond(ex, CommonErrorCode.INVALID_JSON, headers, status, request);
    }

    /** 그 밖에 Spring이 내는 오류(없는 주소, 지원하지 않는 요청 방식 등)는 상태로 오류 코드를 고른다. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respond(ex, toErrorCode(status), headers, status, request);
    }

    private ResponseEntity<Object> respondInvalidInput(
            Exception ex, List<InputError> errors, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = toProblem(CommonErrorCode.INVALID_INPUT, status);
        problem.setProperty("errors", errors);
        return super.handleExceptionInternal(ex, problem, headers, status, request);
    }

    private ResponseEntity<Object> respond(
            Exception ex, ErrorCode errorCode, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("요청을 처리하지 못했습니다: {}", request.getDescription(false), ex);
        }
        return super.handleExceptionInternal(ex, toProblem(errorCode, status), headers, status, request);
    }

    private ProblemDetail toProblem(ErrorCode errorCode, HttpStatusCode status) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, errorCode.message());
        problem.setProperty("code", errorCode.name());
        return problem;
    }

    private ErrorCode toErrorCode(HttpStatusCode status) {
        return switch (status.value()) {
            case 401 -> CommonErrorCode.UNAUTHORIZED;
            case 403 -> CommonErrorCode.FORBIDDEN;
            case 404 -> CommonErrorCode.NOT_FOUND;
            case 405 -> CommonErrorCode.METHOD_NOT_ALLOWED;
            case 413 -> CommonErrorCode.PAYLOAD_TOO_LARGE;
            case 415 -> CommonErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case 429 -> CommonErrorCode.TOO_MANY_REQUESTS;
            default -> status.is5xxServerError() ? CommonErrorCode.INTERNAL_ERROR : CommonErrorCode.BAD_REQUEST;
        };
    }

    private Stream<InputError> toInputErrors(ParameterValidationResult result) {
        if (result instanceof ParameterErrors parameterErrors) {
            return parameterErrors.getAllErrors().stream().map(this::toInputError);
        }
        String field = result.getMethodParameter().getParameterName();
        return result.getResolvableErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .map(message -> new InputError(field, message));
    }

    private InputError toInputError(ObjectError error) {
        if (error instanceof FieldError fieldError) {
            return new InputError(fieldError.getField(), toMessage(fieldError));
        }
        return new InputError(null, error.getDefaultMessage());
    }

    private String toMessage(FieldError error) {
        if (!error.isBindingFailure()) {
            return error.getDefaultMessage();
        }
        // 값을 바꾸지 못했을 때 Spring이 만드는 문구에는 Java 클래스 이름이 들어 있어 쓰지 않는다
        return error.getRejectedValue() == null ? REQUIRED_MESSAGE : WRONG_TYPE_MESSAGE;
    }

}
