package com.wjh.knowledge.compilation.search.feign;

import com.wjh.knowledge.compilation.search.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.List;
import java.util.Set;

/**
 * 用户服务Feign客户端接口
 */
@FeignClient(name = "Knowledge-Compilation-User")
public interface UserFeignService {

    @PostMapping("/knowledge/compilation/user/follow/check/isFollowed")
    Result<Set<String>> checkIsFollowed(@RequestHeader("X-User-Context") String userContext,
                                        @RequestBody List<String> targetUserList);
}
