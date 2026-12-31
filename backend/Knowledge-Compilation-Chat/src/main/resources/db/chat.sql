-- 在 knowledge_compilation_chat 库中手动执行，使用 InnoDB 和 utf8mb4。
-- 适用于新库。若有旧表，先核对结构再执行迁移。
CREATE TABLE IF NOT EXISTS chat_conversation (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_min_id BIGINT NOT NULL, user_max_id BIGINT NOT NULL,
    last_message_id BIGINT DEFAULT NULL, update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_users(user_min_id, user_max_id)
);

CREATE TABLE IF NOT EXISTS chat_user_conversation (
    user_id BIGINT NOT NULL, conversation_id BIGINT NOT NULL,
    last_read_msg_id BIGINT DEFAULT 0, unread_count INT DEFAULT 0, is_top TINYINT DEFAULT 0,
    PRIMARY KEY(user_id, conversation_id)
);

CREATE TABLE IF NOT EXISTS chat_message (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    conversation_id BIGINT NOT NULL, sender_id BIGINT NOT NULL, receiver_id BIGINT NOT NULL,
    client_msg_id VARCHAR(64) NOT NULL, content TEXT NOT NULL, type TINYINT DEFAULT 1,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_sender_msg(sender_id, client_msg_id),
    INDEX idx_conversation(conversation_id, id)
);
