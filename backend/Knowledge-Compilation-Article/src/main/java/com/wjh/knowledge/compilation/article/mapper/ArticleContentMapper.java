package com.wjh.knowledge.compilation.article.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.article.entity.ArticleContent;
import org.apache.ibatis.annotations.Update;

public interface ArticleContentMapper extends BaseMapper<ArticleContent> {

    @Update("update article_content set body = #{body} where article_id = #{id}")
    void updateContent(String body, Long id);
}
