package com.wjh.knowledge.compilation.user.utils;

import com.wjh.knowledge.compilation.user.service.LoginStrategy;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @author wjh
 * @description登录策略工厂类
 * @date 2026/12/15
 */
@Component
public class LoginStrategyFactory {

    private static final Map<String, LoginStrategy> loginStrategyMap = new HashMap<>();

    public LoginStrategyFactory (List<LoginStrategy> loginStrategies) {
        for (LoginStrategy loginStrategy : loginStrategies) {
            loginStrategyMap.put(loginStrategy.getLoginType(), loginStrategy);
        }
    }

    public LoginStrategy getLoginStrategy (String loginType) {
        return loginStrategyMap.get(loginType);
    }
}
