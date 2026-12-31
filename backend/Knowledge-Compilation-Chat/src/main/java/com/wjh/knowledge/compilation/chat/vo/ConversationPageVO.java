package com.wjh.knowledge.compilation.chat.vo;

import lombok.Value;
import java.util.List;

@Value
public class ConversationPageVO {
    List<ConversationVO> items;
    boolean hasMore;
    String nextCursor;
}
