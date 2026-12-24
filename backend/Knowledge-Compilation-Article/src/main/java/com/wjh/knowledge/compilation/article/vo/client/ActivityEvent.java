package com.wjh.knowledge.compilation.article.vo.client;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@Builder
public class ActivityEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long actorUserId;

    private Integer actionType;

    private Integer targetType;

    private Long targetId;

    private Long articleId;

    private Integer visibility;

    private String targetTitleSnapshot;

    private String contentExcerptSnapshot;

    private LocalDateTime createdAt;
}
