package com.wjh.knowledge.compilation.search.controller;

import com.wjh.knowledge.compilation.search.exception.SearchException;
import com.wjh.knowledge.compilation.search.result.Result;
import com.wjh.knowledge.compilation.search.service.SearchService;
import com.wjh.knowledge.compilation.search.vo.UserSearchVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/knowledge/compilation/search")
public class SearchController {

    @Autowired
    private SearchService searchService;

    @PostMapping("/users")
    public Result<UserSearchVO> searchUsers (@RequestParam String keyword, @RequestParam Integer page, @RequestParam Integer size) {
        try {
            searchService.searchUser(keyword, page, size);
        } catch (RuntimeException e) {
            return Result.error(e.getMessage());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试");
        }
        return Result.success(searchService.searchUser(keyword, page, size), "搜索成功");
    }
}
