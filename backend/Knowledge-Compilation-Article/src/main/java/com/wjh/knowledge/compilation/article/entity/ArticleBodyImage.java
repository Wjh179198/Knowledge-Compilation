package com.wjh.knowledge.compilation.article.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;

@Getter
@Setter
@TableName("article_body_image")
@Builder
public class ArticleBodyImage implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableField("article_id")
    private Long articleId;

    @TableField("after_line")
    private Integer afterLine;

    @TableField("sort_order")
    private Integer sortOrder;

    @TableField("image_path")
    private String imagePath;
}
