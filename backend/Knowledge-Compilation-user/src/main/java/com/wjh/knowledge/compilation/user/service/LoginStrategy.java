package com.wjh.knowledge.compilation.user.service;

import com.wjh.knowledge.compilation.user.dto.LoginRequestDTO;
import com.wjh.knowledge.compilation.user.vo.LoginResponseVO;

public interface LoginStrategy {

    LoginResponseVO login (LoginRequestDTO loginRequestDTO);

    String getLoginType();
}
