package com.wjh.knowledge.compilation.user.service;

import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.vo.*;
import com.wjh.knowledge.compilation.user.vo.kafka.UserFollowVO;
import org.apache.kafka.clients.consumer.ConsumerRecord;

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

    UserHomeVO getUserHome(Long userId);

    UserSearchFollowVO getFollowing(Long userId, Long cursor, Integer size);

    UserSearchFollowVO getFollowers(Long userId, Long cursor, Integer size);

    UserActivityVO getUserActivities(Long userId, Long cursor, Integer size);

    void listenNotification(ConsumerRecord<String, String> record);

    NotificationFeedVO getNotifications(Integer size, String cursor);

    Map<String, Long> getNotificationsUnreadCount();

    Map<String, Long> readNotification(Long notificationId);

    Map<String, Long> readAllNotifications();

    List<Long> getFollowers(Long userId);

    UserMutualVO getMutualFollows (Integer size, String cursor);
}
