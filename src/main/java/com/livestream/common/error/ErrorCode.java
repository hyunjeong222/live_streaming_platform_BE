package com.livestream.common.error;

import org.springframework.http.HttpStatus;

/**
 * 오류 코드. 기능마다 이 인터페이스를 구현한 enum을 둔다(예: 회원 오류는 회원 패키지).
 * enum 이름이 응답의 {@code code}로 나가고 프론트가 이 값으로 오류를 구분하므로, 한번 쓴 이름은 바꾸지 않는다.
 */
public interface ErrorCode {

    String name();

    HttpStatus status();

    /** 사용자에게 보여 줄 한국어 안내 문구 */
    String message();

}
