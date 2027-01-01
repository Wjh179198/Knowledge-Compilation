package com.wjh.knowledge.compilation.chat.service;

public interface ChatUnreadService {
    long total(long userId);
    int count(long userId, long conversationId);
    int clear(long userId, long conversationId);
}
