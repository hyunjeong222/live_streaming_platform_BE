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

}
