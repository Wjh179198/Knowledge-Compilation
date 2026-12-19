package com.wjh.knowledge.compilation.user.vo.kafka;

import lombok.Data;

import java.io.Serializable;

@Data
public class UserToElasticsearchVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 用户ID */
    private String id;
    /** 用户名 */
    private String nickname;
    /** 头像 */
    private String avatarUrl;
    /** 手机号 */
    private String phone;
    /** 是否大V */
    private String isVerified;
    /** 粉丝数 */
    private String followerCount;
    /** 文章数 */
    private String articleCount;
    /** 账号状态 */
    private String accountStatus;
}
