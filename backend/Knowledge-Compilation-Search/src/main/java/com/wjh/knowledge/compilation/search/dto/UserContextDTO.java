package com.wjh.knowledge.compilation.search.dto;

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
}
