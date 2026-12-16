package com.wjh.knowledge.compilation.search.service;

import com.wjh.knowledge.compilation.search.vo.UserSearchVO;

public interface SearchService {

    UserSearchVO searchUser(String keyword, Integer page, Integer size);
}
