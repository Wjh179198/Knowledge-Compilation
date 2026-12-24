package com.wjh.knowledge.compilation.article.vo.client;

import lombok.Data;

import java.io.Serializable;

@Data
public class UserAccountVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String nickname;

    private String avatarUrl;
}
