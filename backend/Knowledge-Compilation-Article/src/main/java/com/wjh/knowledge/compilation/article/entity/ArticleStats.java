package com.wjh.knowledge.compilation.article.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.time.LocalDateTime;

@Getter
@Setter
@TableName("article_stats")
@Builder
public class ArticleStats implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "article_id", type = IdType.INPUT)
    private Long articleId;

    @TableField("view_count")
    private Long viewCount;

    @TableField("like_count")
    private Long likeCount;

    @TableField("favorite_count")
    private Long favoriteCount;

    @TableField("comment_count")
    private Long commentCount;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
