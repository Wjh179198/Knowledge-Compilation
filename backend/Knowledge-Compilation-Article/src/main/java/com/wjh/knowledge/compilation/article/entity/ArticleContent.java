package com.wjh.knowledge.compilation.article.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;

@Getter
@Setter
@TableName("article_content")
@Builder
public class ArticleContent implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "article_id", type = IdType.INPUT)
    private Long articleId;

    private String body;
}
