package com.jrl.common;

/**
 * AI 调用失败的业务异常。携带面向用户的中文提示和对应的 HTTP 语义错误码，
 * 由全局异常处理器统一转换成 Result，前端可据此标红并给出操作指引。
 */
public class AiCallException extends RuntimeException {

    private final int code;

    public AiCallException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
