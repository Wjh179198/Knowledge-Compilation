package com.wjh.knowledge.compilation.user.client;

import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.vo.client.ArticleVO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

@FeignClient("Knowledge-Compilation-Article")
public interface ArticleClient {

    @GetMapping("/knowledge/compilation/article/{userId}/articleIds")
    Result<List<ArticleVO>> getArticleIdsByUserId(@PathVariable("userId") String userId,
            @RequestParam("size") int size, @RequestParam(value = "beforeId", required = false) Long beforeId,
            @RequestParam("recent") boolean recent);
}
