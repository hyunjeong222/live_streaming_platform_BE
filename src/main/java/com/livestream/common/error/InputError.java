package com.livestream.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 입력값 오류 하나.
 *
 * @param field   틀린 항목(예: {@code email}, {@code tags[2]}). 여러 값을 함께 봐야 하는 오류면 null이고 응답에서 빠진다.
 * @param message 틀린 이유
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record InputError(String field, String message) {
}
