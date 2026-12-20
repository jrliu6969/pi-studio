-- PI Studio 业务存储表结构（MySQL 8.x，InnoDB / utf8mb4）
-- 应用启动时自动执行（MysqlKeyValueStore 初始化），业务数据全部落在 MySQL。
--
-- 说明：业务组件统一通过 KeyValueStore 抽象读写 MySQL，不同业务数据使用独立 namespace：
--   conversations   会话与消息（含引用/深度思考步骤）
--   users           用户账号（BCrypt 密码哈希、角色）
--   feedback        回答反馈
--   eval-report     最近一次评测报告
--   ai-usage        按日 AI 调用统计
--   rate-limit      限流窗口计数
--   jwt-revoked     退出登录 Token 黑名单（带 TTL）
--   documents       文档元数据注册表
--   document_hashes 文档内容哈希去重索引
--   bm25            BM25 索引快照
--   agent_sessions  Agent 会话记忆
--   rag-dedupe      高级 RAG 切片去重指纹
CREATE TABLE IF NOT EXISTS kv_store (
    namespace   VARCHAR(128)  NOT NULL COMMENT '业务命名空间',
    k           VARCHAR(512)  NOT NULL COMMENT '业务键',
    v           LONGTEXT      NULL     COMMENT '业务值（JSON 或文本）',
    expire_at   BIGINT        NOT NULL DEFAULT 0 COMMENT '过期时间戳(ms)，0 表示永不过期',
    updated_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (namespace, k),
    KEY idx_kv_store_expire (expire_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PI Studio 业务键值存储表';