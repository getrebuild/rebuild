# REBUILD AI 编码规范

完整规范在 `@rbv/AGENTS.md`（`@rbv` 商业子模块），开始编码前必须先读取该文件。

- 文件位置：`@rbv/AGENTS.md`（相对主仓根目录）
- 如果文件不存在，建议先初始化子模块：

```bash
git submodule update --init @rbv
```

在子模块暂不可用时，至少遵守以下底线：

- 不启动服务、不连数据库；编译验证只在 TEMP 镜像副本中执行。
- Service 事务由 `application-bean.xml` 自动声明；不另加 `@Transactional`，特殊需求才用 `TransactionManual`。
- 业务实体 CRUD 用 `EntityHelper` + `Application.getBestService`；查询参数绑定。
- 主树不 import `com.rebuild.rbv.*`。
- 不修改 `src/main/resources/i18n`；不提交构建产物与密钥。
- 手机端（`rebuild-mob`）仅商业版提供，免费版不包含手机端；调整收费能力或免费版功能时无需考虑手机端。
- 手机端规范见 `rebuild-mob` 仓库根目录的 `AGENTS.md`。
