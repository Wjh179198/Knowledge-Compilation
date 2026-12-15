package com.wjh.knowledge.compilation.user.service.impl;

import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.vo.CurrentUserVO;

public interface UserService {

    CurrentUserVO updateProfile(UpdateProfileRequestDTO updateProfileRequestDTO);

    void updatePassword(UpdatePasswordRequestDTO updatePasswordRequestDTO, String token);

    void logout(String token);

}
