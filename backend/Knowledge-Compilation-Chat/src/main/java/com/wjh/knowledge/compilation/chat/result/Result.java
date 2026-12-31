package com.wjh.knowledge.compilation.chat.result;

import lombok.Value;

@Value
public class Result<T> {
    int code;
    String msg;
    T data;

    public static <T> Result<T> success(T data) {
        return new Result<>(200, "操作成功", data);
    }
}
