package com.wjh.knowledge.compilation.user.dto;

import lombok.Data;

@Data
public class LoginRequestDTO {

    /**手机号*/
    private String phone;
    /**密码*/
    private String password;
    /**验证码*/
    private String code;
    /**登录类型*/
    private String loginType;
}
