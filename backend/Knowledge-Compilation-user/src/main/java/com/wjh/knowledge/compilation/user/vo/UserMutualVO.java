package com.wjh.knowledge.compilation.user.vo;

import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class UserMutualVO {

    private List<UserContextDTO> items;

    private String nextCursor;

    private Boolean hasMore;
}
