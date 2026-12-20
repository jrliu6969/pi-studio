package com.jrl.store;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 存储层配置：支持 MySQL 与本地内存两种模式。
 * type=auto（默认）：配置了 MYSQL_PASSWORD 且 MySQL 可用时使用 MySQL，否则临时降级为本地内存。
 * 密码只能通过环境变量 MYSQL_PASSWORD 注入，禁止写入配置文件或代码。
 */
@ConfigurationProperties(prefix = "app.store")
public class StoreProperties {

    /** auto（默认，自动探测 MySQL，不可用则临时内存）| mysql | memory */
    private String type = "auto";

    /** MySQL 不可用时是否自动降级为本地内存（默认 true）；false 则启动失败 */
    private boolean fallbackToMemory = true;

    private String host = "localhost";
    private int port = 3306;
    private String database = "pi_studio";
    private String username = "pi_studio";
    private String password = "";
    private int maxPoolSize = 10;

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public boolean isFallbackToMemory() {
        return fallbackToMemory;
    }

    public void setFallbackToMemory(boolean fallbackToMemory) {
        this.fallbackToMemory = fallbackToMemory;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getDatabase() {
        return database;
    }

    public void setDatabase(String database) {
        this.database = database;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public int getMaxPoolSize() {
        return maxPoolSize;
    }

    public void setMaxPoolSize(int maxPoolSize) {
        this.maxPoolSize = maxPoolSize;
    }

    public String jdbcUrl() {
        return "jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useUnicode=true&characterEncoding=utf8&useSSL=false"
                + "&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
                + "&rewriteBatchedStatements=true";
    }
}
