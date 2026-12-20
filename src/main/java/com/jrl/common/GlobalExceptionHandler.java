package com.jrl.common;

import com.jrl.util.AiErrorResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

/**
 * 统一异常处理：避免把内部异常信息、技术堆栈直接暴露给前端。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @Autowired
    private AiErrorResolver errorResolver;

    @ExceptionHandler(IllegalArgumentException.class)
    public Result<Void> handleIllegalArgument(IllegalArgumentException e) {
        logger.warn("请求参数不合法: {}", e.getMessage());
        return Result.badRequest(e.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Result<Void> handleUploadTooLarge(MaxUploadSizeExceededException e) {
        logger.warn("上传文件过大");
        return Result.error(413, "文件过大，请控制在 10MB 以内");
    }

    @ExceptionHandler(MultipartException.class)
    public Result<Void> handleMultipart(MultipartException e) {
        logger.warn("文件上传失败: {}", e.getMessage());
        return Result.badRequest("文件上传失败，请检查文件是否为空或过大");
    }

    @ExceptionHandler(AiCallException.class)
    public Result<Void> handleAiCall(AiCallException e) {
        // AI 异常已在 service 层记录精简日志，这里不再重复打印
        String message = e.getMessage();
        if (AiErrorResolver.isMissingModelKey(e)) {
            message = AiErrorResolver.MISSING_API_KEY_HINT;
        } else if (AiErrorResolver.isQdrantUnavailable(e)) {
            message = AiErrorResolver.QDRANT_UNAVAILABLE_HINT;
        }
        return Result.error(e.getCode(), message);
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public Result<Void> handleAccessDenied(org.springframework.security.access.AccessDeniedException e) {
        return Result.forbidden("没有权限访问该资源");
    }

    @ExceptionHandler(Exception.class)
    public Result<Void> handleUnexpected(Exception e) {
        String message = errorResolver.resolve(e);
        // 只打一行摘要，不打完整堆栈（StackTrace 由应用日志按需单独开启）
        logger.error("[未捕获异常] {}", message);
        return Result.error(message);
    }
}
