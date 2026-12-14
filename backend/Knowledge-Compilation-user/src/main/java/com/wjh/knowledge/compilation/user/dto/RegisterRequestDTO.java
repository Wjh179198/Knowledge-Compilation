package com.wjh.knowledge.compilation.user.dto;

import lombok.Data;

/**
 * 注册请求参数DTO
 */
@Data
public class RegisterRequestDTO {
    /**手机号 */
    private String phone;
    /**密码 */
    private String password;
    /**验证码 */
    private String code;
}
