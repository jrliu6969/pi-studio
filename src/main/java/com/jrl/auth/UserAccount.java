package com.jrl.auth;

import java.util.List;

/** 用户账户：用户名、BCrypt 密码哈希、角色列表、是否启用。 */
public record UserAccount(String username, String passwordHash, List<String> roles, boolean enabled) {

    public static UserAccount of(String username, String passwordHash, List<String> roles) {
        return new UserAccount(username, passwordHash, roles, true);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }
}
