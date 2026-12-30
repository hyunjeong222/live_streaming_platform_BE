package com.livestream.common.error;

import lombok.Getter;

/** 기능 코드가 오류 코드를 담아 던지는 예외. 응답은 {@link GlobalExceptionHandler}가 만든다. */
@Getter
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
    }

    /** 외부 연동 실패처럼 다른 예외 때문에 생긴 오류. 원인은 응답에 나가지 않고, 서버 오류(5xx)면 로그에 남는다. */
    public BusinessException(ErrorCode errorCode, Throwable cause) {
        super(errorCode.message(), cause);
        this.errorCode = errorCode;
    }

}
