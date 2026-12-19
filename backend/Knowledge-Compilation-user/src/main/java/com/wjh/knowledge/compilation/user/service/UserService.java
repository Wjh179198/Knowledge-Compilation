package com.wjh.knowledge.compilation.user.service;

import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.vo.CurrentUserVO;
import com.wjh.knowledge.compilation.user.vo.FollowResponseVO;
import com.wjh.knowledge.compilation.user.vo.UserSearchVO;
import com.wjh.knowledge.compilation.user.vo.kafka.UserFollowVO;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface UserService {

    CurrentUserVO updateProfile(UpdateProfileRequestDTO updateProfileRequestDTO);

    void updatePassword(UpdatePasswordRequestDTO updatePasswordRequestDTO, String token);

    void logout(String token);

    Set<String> getFollowedUser(List<String> targetUserList);

    FollowResponseVO follow(Long userId);

    void sync(UserFollowVO event) throws IOException;

    FollowResponseVO unfollow(Long userId);

    Map<String, String> getFollowRelationships(List<String> targetUserList);

    UserSearchVO searchUser(String keyword, Integer page, Integer size);
}
