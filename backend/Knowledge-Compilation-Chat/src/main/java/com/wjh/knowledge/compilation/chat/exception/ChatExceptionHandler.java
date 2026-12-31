package com.wjh.knowledge.compilation.chat.exception;

import com.wjh.knowledge.compilation.chat.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Slf4j
@RestControllerAdvice
public class ChatExceptionHandler {
    @ExceptionHandler(ChatException.class)
    public ResponseEntity<Result<Void>> chatError(ChatException ex) {
        return error(ex.getCode(), ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<Void>> invalidParameter() {
        return error(400, "请求参数格式不正确");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> unavailable(Exception ex) {
        log.error("私聊查询失败", ex);
        return error(503, "私聊服务暂时不可用");
    }

    private ResponseEntity<Result<Void>> error(int code, String msg) {
        return ResponseEntity.status(code).body(new Result<>(code, msg, null));
    }
}
