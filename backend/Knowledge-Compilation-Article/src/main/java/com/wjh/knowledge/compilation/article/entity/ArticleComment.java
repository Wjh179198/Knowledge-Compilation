package com.wjh.knowledge.compilation.article.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.time.LocalDateTime;

@Getter
@Setter
@TableName("article_comment")
public class ArticleComment implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("article_id")
    private Long articleId;

    @TableField("author_id")
    private Long authorId;

    @TableField("author_nickname")
    private String authorNickname;

    @TableField("author_avatarUrl")
    private String authorAvatarUrl;

    @TableField("parent_comment_id")
    private Long parentCommentId;

    @TableField("root_comment_id")
    private Long rootCommentId;

    @TableField("reply_to_user_id")
    private Long replyToUserId;

    @TableField("reply_to_user_nickname")
    private String replyToUserNickname;

    private String content;

    @TableField("like_count")
    private Long likeCount;

    @TableField("reply_count")
    private Long replyCount;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
