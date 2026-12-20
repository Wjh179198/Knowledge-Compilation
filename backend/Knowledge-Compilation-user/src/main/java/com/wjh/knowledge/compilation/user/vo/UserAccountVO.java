package com.wjh.knowledge.compilation.user.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class UserAccountVO {

    private String id;

    private String nickname;

    private String avatarUrl;

    private Boolean isVerified;

    private String bio;

    private String relationship;
}
