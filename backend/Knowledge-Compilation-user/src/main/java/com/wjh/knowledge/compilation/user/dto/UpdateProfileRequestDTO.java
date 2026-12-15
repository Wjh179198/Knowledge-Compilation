package com.wjh.knowledge.compilation.user.dto;

import lombok.Data;

@Data
public class UpdateProfileRequestDTO {

    private String userId;

    private String nickname;

    private String avatarUrl;

    private String bio;
}
