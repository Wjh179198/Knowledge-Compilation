package com.wjh.knowledge.compilation.article.dto;

import lombok.Data;

import java.io.Serializable;

@Data
public class UserContextDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 用户ID */
    private Long id;

    /** 昵称 */
    private String nickname;

    /** 头像地址 */
    private String avatarUrl;

    /** 登录时是否为大 V，旧会话可能为空。 */
    private Boolean isVerified;
}
