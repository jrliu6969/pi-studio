# Contributing

欢迎提交 Issue 和 PR。

## 开发环境

- JDK 21（LTS）、Maven 3.6+
- 可选 Qdrant（`docker run -d -p 6333:6333 -p 6334:6334 qdrant/qdrant:v1.18.3`）
- 环境变量 `DASHSCOPE_API_KEY`（默认供应商）

## 提交流程

1. Fork 并创建分支
2. 修改代码，补充或更新单元测试
3. 运行 `mvn test` 确保全部通过
4. 如修改接口，请同步更新 Swagger 中文说明与 README
5. 提交 PR，说明改动原因、实现方式与验证结果

## 真实环境冒烟

启动应用与 Qdrant 后可以运行：

```bash
node scripts/e2e-qdrant.mjs
```

脚本会创建临时测试租户并在结束时清理数据（会调用真实模型，约十余次请求）。