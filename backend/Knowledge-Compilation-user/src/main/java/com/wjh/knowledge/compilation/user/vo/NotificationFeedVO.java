package com.wjh.knowledge.compilation.user.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class NotificationFeedVO {

    private List<NotificationVO> items;

    private Boolean hasMore;

    private String nextCursor;
}
