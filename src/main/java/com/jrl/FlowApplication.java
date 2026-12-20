package com.jrl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class FlowApplication {

    private static final Logger logger = LoggerFactory.getLogger(FlowApplication.class);

    public static void main(String[] args) {
        ConfigurableApplicationContext ctx = SpringApplication.run(FlowApplication.class, args);
        String port = ctx.getEnvironment().getProperty("server.port", "8080");
        logger.info("PI Studio 已启动：对话工作台 http://localhost:{}/ ｜ 控制台 /console.html ｜ 接口文档 /swagger-ui.html", port);
    }
}
