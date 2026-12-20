package com.jrl.security;

import com.jrl.auth.UserStore;
import com.jrl.common.Result;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 用户管理：启用鉴权后仅 ADMIN 可操作；默认放行模式下任何人可调用（与全局策略一致）。 */
@RestController
@RequestMapping("/api/auth/users")
public class UserController {

    private final UserStore userStore;
    private final SecurityProperties properties;

    public UserController(UserStore userStore, SecurityProperties properties) {
        this.userStore = userStore;
        this.properties = properties;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Map<String, Object>> list() {
        List<String> names = userStore.listUsernames();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("count", names.size());
        data.put("usernames", names);
        data.put("authEnabled", properties.isEnabled());
        return Result.success(data);
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Result<String> create(@RequestBody(required = false) CreateUserRequest request) {
        if (request == null || request.username() == null || request.password() == null) {
            return Result.badRequest("请输入 username 和 password");
        }
        if (userStore.exists(request.username())) {
            return Result.badRequest("用户已存在");
        }
        List<String> roles = request.roles() == null || request.roles().isEmpty()
                ? List.of("ROLE_USER") : request.roles();
        try {
            userStore.createUser(request.username(), request.password(), roles);
            return Result.success("用户创建成功");
        } catch (IllegalArgumentException e) {
            return Result.badRequest(e.getMessage());
        }
    }

    @DeleteMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Result<String> delete(@RequestParam String username) {
        if (!userStore.exists(username)) {
            return Result.notFound("用户不存在");
        }
        userStore.delete(username);
        return Result.success("用户已删除");
    }

    public record CreateUserRequest(String username, String password, List<String> roles) {}
}
