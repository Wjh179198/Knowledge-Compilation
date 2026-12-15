package com.wjh.knowledge.compilation.user.vo;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class CurrentUserVO {
    private final String id;
    private final String nickname;
    private final String avatarUrl;
    private final String bio;
    private final boolean verified;
}
