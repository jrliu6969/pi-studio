package com.jrl.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI 元信息：Swagger UI 展示用。 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI pimodeOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("PI Studio API")
                        .version("1.0.0")
                        .description("统一问答、知识库 RAG、拍照识别、AI Agent、多模态与运维接口。"
                                + "响应体统一为 Result<T>{code,message,data,timestamp,traceId}。")
                        .contact(new Contact().name("PI Studio")));
    }
}
