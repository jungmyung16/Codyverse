package com.codyverse.server.global.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 내용을 확인해 주세요."),
    INVALID_AVATAR(HttpStatus.BAD_REQUEST, "선택할 수 없는 아바타예요."),
    AVATAR_SELECTION_REQUIRED(HttpStatus.CONFLICT, "기본 아바타를 먼저 선택해 주세요."),
    INVALID_EQUIPMENT(HttpStatus.BAD_REQUEST, "해당 슬롯에 착용할 수 없는 아이템이에요."),
    SESSION_REQUIRED(HttpStatus.UNAUTHORIZED, "로그인이 필요해요."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "이 작업을 수행할 권한이 없어요."),
    CSRF_INVALID(HttpStatus.FORBIDDEN, "요청을 확인할 수 없어요. 새로고침 후 다시 시도해 주세요."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 정보를 찾을 수 없어요."),
    QUESTION_CHANGED(HttpStatus.CONFLICT, "오늘의 질문이 바뀌었어요."),
    ANSWER_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 이 질문에 답변을 등록했어요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했어요. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }
}
