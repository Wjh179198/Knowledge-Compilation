package com.wjh.knowledge.compilation.chat.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wjh.knowledge.compilation.chat.dto.ChatUnreadChanged;
import com.wjh.knowledge.compilation.chat.dto.SendMessageDTO;
import com.wjh.knowledge.compilation.chat.dto.SendResult;
import com.wjh.knowledge.compilation.chat.exception.ChatException;
import com.wjh.knowledge.compilation.chat.service.ChatAuthService;
import com.wjh.knowledge.compilation.chat.service.ChatService;
import com.wjh.knowledge.compilation.chat.websocket.ChatSessions;
import com.wjh.knowledge.compilation.chat.websocket.ChatSessions.Connection;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;

@Controller
@Slf4j
@RequiredArgsConstructor
public class ChatWebSocketController extends TextWebSocketHandler {
    private final ChatSessions sessions;
    private final ChatAuthService auth;
    private final ChatService chat;
    private final ObjectMapper json;

    // 仅通知本人的在线页面刷新角标，不向对方发送已读回执。
    @TransactionalEventListener
    public void unreadChanged(ChatUnreadChanged change) {
        String payload = event("CHAT_UNREAD_CHANGED")
                .put("conversationId", Long.toString(change.getConversationId())).toString();
        sessions.push(change.getUserId(), null, payload);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.opened(session);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage text) {
        Connection client = sessions.get(session);
        if (client == null) return;
        String requestId = null;
        try {
            JsonNode frame = json.readTree(text.getPayload());
            if (frame == null || !frame.isObject()) throw new ChatException(400, "消息格式无效");
            String type = frame.path("type").textValue();
            if (client.getUserId() == null) {
                if (!"AUTH".equals(type)) throw ChatException.unauthorized();
                String token = frame.path("token").textValue();
                long user = auth.authenticate(token, false);
                sessions.bind(client, token, user, event("AUTH_OK").put("userId", Long.toString(user)).toString());
                return;
            }
            if ("PING".equals(type)) {
                sessions.check(client, false);
                sessions.send(client, event("PONG").toString());
                return;
            }
            requestId = frame.path("requestId").textValue();
            if (!"CHAT_SEND".equals(type) || requestId == null || requestId.trim().isEmpty() || requestId.length() > 64) {
                throw new ChatException(400, "事件类型或请求 ID 无效");
            }
            sessions.check(client, true);
            JsonNode data = frame.path("message");
            if (!data.path("type").isIntegralNumber() || !data.path("receiverId").isTextual()
                    || !data.path("clientMsgId").isTextual() || !data.path("content").isTextual()) {
                throw new ChatException(400, "消息格式无效");
            }
            SendResult result = chat.send(client.getUserId(), json.treeToValue(data, SendMessageDTO.class));
            // Service 事务已提交，发送确认和新消息使用同一份数据库记录。
            ObjectNode ack = event("CHAT_ACK").put("requestId", requestId);
            ack.set("message", json.valueToTree(result.getMessage()));
            sessions.send(client, json.writeValueAsString(ack));
            if (result.isCreated()) {
                ObjectNode push = event("CHAT_MESSAGE");
                push.set("message", ack.get("message"));
                String payload = json.writeValueAsString(push);
                sessions.push(result.getMessage().getReceiverId(), null, payload);
                sessions.push(client.getUserId(), client, payload);
            }
        } catch (ChatException ex) {
            error(client, requestId, ex.getCode(), ex.getMessage());
        } catch (IOException invalid) {
            error(client, requestId, 400, "消息格式无效");
        } catch (RuntimeException failure) {
            log.error("处理私聊消息失败，连接 {}", session.getId(), failure);
            error(client, requestId, 503, "私聊服务暂时不可用");
        }
    }

    private ObjectNode event(String type) {
        return json.createObjectNode().put("type", type);
    }

    private void error(Connection client, String requestId, int code, String message) {
        ObjectNode frame = event("ERROR").put("code", code).put("msg", message);
        if (requestId != null && requestId.length() <= 64) frame.put("requestId", requestId);
        sessions.send(client, frame.toString());
        if (code == 401) sessions.close(client, ChatSessions.UNAUTHORIZED);
        else if (client.getUserId() == null) sessions.close(client, CloseStatus.POLICY_VIOLATION);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(sessions.get(session));
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable cause) {
        sessions.close(sessions.get(session), CloseStatus.SERVER_ERROR);
    }
}
