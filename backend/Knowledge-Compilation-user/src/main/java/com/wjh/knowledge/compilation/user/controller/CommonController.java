package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.utils.AliOssUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/knowledge/compilation/common")
public class CommonController {

    @Autowired
    private AliOssUtil aliOssUtil;

    /**
     * 上传文件
     * @param file 文件
     * @return 文件上传路径
     */
    @PostMapping("/upload")
    public Result<String> uploadFile (MultipartFile file) throws IOException {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        String originalFilename = file.getOriginalFilename();
        String extension = originalFilename.substring(originalFilename.lastIndexOf("."));
        String objectName = UUID.randomUUID().toString().substring(0, 8) + extension;
        String upload = aliOssUtil.upload(file.getBytes(), objectName);
        return Result.success(upload);
    }
}
