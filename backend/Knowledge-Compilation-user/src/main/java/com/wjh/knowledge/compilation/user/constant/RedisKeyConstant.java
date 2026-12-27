package com.wjh.knowledge.compilation.user.constant;

public class RedisKeyConstant {
    public static final String USER_FOLLOW_ARTICLE_KEY = "user:follow:article:";

    public static final String USER_CODE_KEY = "user:code:"; // 用户验证码

    public static final Long USER_CODE_EXPIRE = 5L; // 用户验证码有效期

    public static final String USER_SEND_CODE_LIMIT_KEY = "user:code:limit:"; // 用户发送验证码频率限制

    public static final String USER_SEND_CODE_LIMIT_WINDOW = "60000"; // 用户发送验证码频率限制窗口期

    public static final Integer USER_SEND_CODE_LIMIT_COUNT = 1; // 用户发送验证码频率限制次数

    public static final String USER_LOGIN_TOKEN_KEY = "user:login:token:"; // 用户登录令牌

    public static final Long USER_LOGIN_TOKEN_EXPIRE = 30L; // 用户登录令牌有效期

    public static final String USER_LOGIN_ERROR_PASSWORD_KEY = "user:login:error:password:"; // 用户登录错误密码次数

    public static final Long USER_LOGIN_ERROR_PASSWORD_EXPIRE = 5L; // 用户登录错误密码次数有效期

    public static final Integer USER_LOGIN_ERROR_PASSWORD_MAX_COUNT = 5; // 用户登录错误密码次数限制

    public static final String USER_FOLLOW_KEY = "user:follow:"; // 用户关注key

    public static final String USER_FOLLOW_VERIFY_KEY = "user:follow:verified:";

    public static final String USER_NOTIFICATION_KEY = "user:notification:";
}
