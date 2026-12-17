package com.wjh.knowledge.compilation.search.controller;

import com.wjh.knowledge.compilation.search.context.UserContext;
import com.wjh.knowledge.compilation.search.exception.SearchException;
import com.wjh.knowledge.compilation.search.result.Result;
import com.wjh.knowledge.compilation.search.service.SearchService;
import com.wjh.knowledge.compilation.search.vo.UserSearchVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/knowledge/compilation/search")
@Slf4j
public class SearchController {

    @Autowired
    private SearchService searchService;

    /**
     * 根据关键字搜索用户
     * @param keyword 关键字
     * @param page 页码
     * @param size 每页大小
     * @param authorization 登录凭证
     * @return 搜索结果
     */
    @PostMapping("/users")
    public Result<UserSearchVO> searchUsers(@RequestParam String keyword, @RequestParam Integer page,
                                            @RequestParam Integer size,
                                            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        if (authorization != null && UserContext.getUserContext() == null) {
            return Result.error("搜索请求缺少登录上下文，请通过网关访问", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            return Result.success(searchService.searchUser(keyword, page, size), "搜索成功");
        } catch (SearchException | IllegalArgumentException e) {
            return Result.error(e.getMessage());
        } catch (RuntimeException e) {
            log.error("用户搜索处理失败, page: {}, size: {}", page, size, e);
            return Result.error("服务器繁忙，请稍后重试");
        }
    }
}
