package com.wjh.knowledge.compilation.user.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class FollowResponseVO {

    private String relationship;

    private Long followerCount;
}
