package com.wjh.knowledge.compilation.user.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.NoArgsConstructor;

@AllArgsConstructor
@NoArgsConstructor
@Builder
public class LoginResponseVO {

    /**登录令牌*/
    private String token;
    /**用户信息*/
    private User user;

    @Builder
    public static class User {
        /**用户id*/
        private Long id;
        /**用户昵称*/
        private String nickname;
    }
}
