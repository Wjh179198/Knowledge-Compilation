package com.wjh.knowledge.compilation.chat.dto;

import com.wjh.knowledge.compilation.chat.vo.PeerVO;
import lombok.Data;

@Data
public class ChatAccessDTO {
    private PeerVO peer;
    private Boolean canSend;
}
