package com.livestream;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// 회원은 DB로 관리하므로, 켤 때마다 임시 사용자와 비밀번호를 만들어 로그에 남기는 기본 설정을 뺀다
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class LiveStreamingPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(LiveStreamingPlatformApplication.class, args);
    }

}
