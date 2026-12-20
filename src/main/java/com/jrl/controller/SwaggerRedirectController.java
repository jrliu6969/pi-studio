package com.jrl.controller;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** 容忍末尾斜杠：/swagger-ui.html/ 统一跳转到 Swagger UI 入口。 */
@Hidden
@Controller
public class SwaggerRedirectController {

    @GetMapping("/swagger-ui.html/")
    public String redirectSwagger() {
        return "redirect:/swagger-ui/index.html";
    }
}
