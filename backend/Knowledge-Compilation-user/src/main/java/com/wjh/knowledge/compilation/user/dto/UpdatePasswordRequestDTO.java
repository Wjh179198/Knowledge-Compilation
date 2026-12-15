package com.wjh.knowledge.compilation.user.dto;

import lombok.Data;

@Data
public class UpdatePasswordRequestDTO {

    private String oldPassword;
    private String newPassword;
}
