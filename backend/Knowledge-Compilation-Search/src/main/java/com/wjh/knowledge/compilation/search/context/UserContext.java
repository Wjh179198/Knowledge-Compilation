package com.wjh.knowledge.compilation.search.context;

import com.wjh.knowledge.compilation.search.dto.UserContextDTO;

/**
 * @author wjh
 * @description 用户上下文
 */
public class UserContext {

    private static final ThreadLocal<UserContextDTO> USER_CONTEXT = new ThreadLocal<>();

    public static void setUserContext(UserContextDTO userContextDTO) {
        USER_CONTEXT.set(userContextDTO);
    }

    public static UserContextDTO getUserContext() {
        return USER_CONTEXT.get();
    }

    public static void removeUserContext() {
        USER_CONTEXT.remove();
    }
}
