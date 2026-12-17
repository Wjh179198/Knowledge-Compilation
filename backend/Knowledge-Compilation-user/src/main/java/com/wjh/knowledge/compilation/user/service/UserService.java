package com.wjh.knowledge.compilation.user.service;

import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.vo.CurrentUserVO;

import java.util.List;
import java.util.Set;

public interface UserService {

    CurrentUserVO updateProfile(UpdateProfileRequestDTO updateProfileRequestDTO);

    void updatePassword(UpdatePasswordRequestDTO updatePasswordRequestDTO, String token);

    void logout(String token);

    Set<String> getFollowedUser(List<String> targetUserList);
}
