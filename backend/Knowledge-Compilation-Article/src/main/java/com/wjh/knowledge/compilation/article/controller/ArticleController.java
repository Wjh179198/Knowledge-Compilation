package com.wjh.knowledge.compilation.article.controller;

import com.wjh.knowledge.compilation.article.context.UserContext;
import com.wjh.knowledge.compilation.article.dto.ArticlePublishDTO;
import com.wjh.knowledge.compilation.article.result.Result;
import com.wjh.knowledge.compilation.article.service.ArticleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Map;

@RestController
@RequestMapping("knowledge/compilation/article")
public class ArticleController {

    @Autowired
    private ArticleService articleService;

    @PostMapping({"", "/publish"})
    public Result<Map<String, String>> publishArticle (@RequestBody ArticlePublishDTO articlePublishDTO) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        String articleId;
        try {
            articleId = articleService.publishArticle(articlePublishDTO);
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
        return Result.success(Collections.singletonMap("id", articleId), "发表成功");
    }
}
