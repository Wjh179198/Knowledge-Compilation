package com.wjh.knowledge.compilation.user.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserHomeVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String id;

    private String nickname;

    private String avatarUrl;

    private String bio;

    private Boolean isVerified;

    private Long followingCount;

    private Long followerCount;

    private Long articleCount;

    private String relationship;
}
