package com.wjh.knowledge.compilation.chat.exception;

import lombok.Getter;

@Getter
public class ChatException extends RuntimeException {
    private final int code;

    public ChatException(int code, String message) {
        super(message);
        this.code = code;
    }

    public static ChatException unauthorized() {
        return new ChatException(401, "登录凭证无效或已过期");
    }
}
