package com.wjh.knowledge.compilation.user.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/knowledge/compilation/user")
public class LoginController {

    @PostMapping("/login")
    public String login() {
        return "login";
    }

}
