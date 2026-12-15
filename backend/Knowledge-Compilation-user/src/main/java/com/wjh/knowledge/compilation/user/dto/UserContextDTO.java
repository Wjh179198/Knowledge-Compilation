package com.wjh.knowledge.compilation.user.dto;

import lombok.Data;

@Data
public class UserContextDTO {

    /** 用户ID */
    private Long id;

    /** 昵称 */
    private String nickname;

    /** 头像地址 */
    private String avatarUrl;
}
