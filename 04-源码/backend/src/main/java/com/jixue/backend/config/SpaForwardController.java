package com.jixue.backend.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaForwardController {

    @GetMapping({
            "/",
            "/login",
            "/a",
            "/a/{*path}",
            "/s",
            "/s/{*path}",
            "/t",
            "/t/{*path}"
    })
    public String forwardToIndex() {
        return "forward:/index.html";
    }
}
