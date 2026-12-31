package com.wjh.knowledge.compilation.chat.vo;

import lombok.Data;

@Data
public class PeerVO {
    private String id;
    private String nickname;
    private String avatarUrl;
    private Boolean isVerified;

}
