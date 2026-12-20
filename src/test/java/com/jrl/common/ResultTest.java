package com.jrl.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Result 统一契约测试：前端依赖 code 判定成功/失败，须锁死各工厂方法的码值。 */
class ResultTest {

    @Test
    @DisplayName("success -> code=200，携带 data")
    void success() {
        Result<String> r = Result.success("ok");
        assertEquals(200, r.getCode());
        assertEquals("ok", r.getData());
        assertTrue(r.getTimestamp() > 0);
    }

    @Test
    @DisplayName("各类错误工厂方法码值正确")
    void errors() {
        assertEquals(500, Result.error("x").getCode());
        assertEquals(502, Result.error(502, "x").getCode());
        assertEquals(400, Result.badRequest("x").getCode());
        assertEquals(401, Result.unauthorized("x").getCode());
        assertEquals(403, Result.forbidden("x").getCode());
        assertEquals(404, Result.notFound("x").getCode());
    }

    @Test
    @DisplayName("错误结果 data 为 null")
    void errorDataNull() {
        assertNull(Result.error("x").getData());
        assertNull(Result.badRequest("x").getData());
    }
}
