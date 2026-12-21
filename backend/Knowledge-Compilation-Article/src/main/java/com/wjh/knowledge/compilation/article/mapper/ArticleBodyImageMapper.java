package com.wjh.knowledge.compilation.article.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wjh.knowledge.compilation.article.entity.ArticleBodyImage;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 图片使用联合主键，单行操作需指定完整位置，不能使用 BaseMapper 的单 ID 方法。 */
public interface ArticleBodyImageMapper extends BaseMapper<ArticleBodyImage> {
    default List<ArticleBodyImage> selectByArticleId(long articleId) {
        return selectList(Wrappers.<ArticleBodyImage>lambdaQuery()
                .eq(ArticleBodyImage::getArticleId, articleId)
                .orderByAsc(ArticleBodyImage::getAfterLine)
                .orderByAsc(ArticleBodyImage::getSortOrder));
    }

    default int deleteAt(long articleId, int afterLine, int sortOrder) {
        return delete(Wrappers.<ArticleBodyImage>lambdaQuery()
                .eq(ArticleBodyImage::getArticleId, articleId)
                .eq(ArticleBodyImage::getAfterLine, afterLine)
                .eq(ArticleBodyImage::getSortOrder, sortOrder));
    }

    void batchInsert(@Param("articleBodyImageList") List<ArticleBodyImage> articleBodyImageList);
}
