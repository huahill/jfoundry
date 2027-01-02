# 框架表结构管理

JFoundry 的四项 JDBC 存储能力（`workflow`、`outbox`、`inbox` 与 `idempotency`）在代码中声明自身的结构契约，
并随构件提供全量建表模板与不可变增量迁移脚本。三个受支持的运行时（Spring Boot、Quarkus 与 Helidon MP）
在启用其中任意一项存储能力时，默认都会在**启动期执行只读结构检查**，确保在后台 worker 启动和承接业务流量之前
暴露缺表、缺约束或 2.0.0 旧结构漏索引等问题。

## 模块划分与边界

结构管理拆分为两个运行时无关模块与轻量运行时装配：

- **只读检查、策略与计划（`jfoundry-schema-jdbc`）**：由 `jfoundry-{workflow,outbox,inbox,idempotency}-jdbc`
  及各运行时装配模块（`jfoundry-schema-spring-boot-autoconfigure`、`jfoundry-schema-quarkus-runtime`、
  `jfoundry-schema-helidon`）自动引入。默认 `MANUAL` 模式下**无需任何 DDL 权限**，对数据库零写入。
- **可选纯 JDBC 迁移器（`jfoundry-schema-migrator-jdbc`）**：仅当应用显式授权自动执行框架表 DDL 时由应用手动引入；
  默认启动器与运行时存储模块绝不传递依赖该模块。

JFoundry 从不将 SQL 模板放到 Flyway 默认的 `db/migration` 路径下，也绝不自动创建、修改或删除业务表。

## 二维策略模型

每条声明的结构要求具备**必要性（Necessity）**，每个迁移步骤具备**执行权限档位（Authorization）**：

- **结构必要性**：
  - `REQUIRED`：保障正确性必需的表、列、主键和唯一约束。缺失、冲突或因无权限导致不可验证时**必然阻断启动**，
    不提供任何可跳过必需检查的配置开关。
  - `RECOMMENDED`：运行期性能与稳定性推荐的索引（例如工作流 `V002` 的任务调度/租约/超时索引）。默认记录持续
    `WARN` 并允许启动；设置 `jfoundry.schema.validation.fail-on-recommended=true` 时阻断启动。
  - `OPTIONAL`：建议性结构项，永不阻断启动。
- **迁移执行权限**：
  - `SAFE`：创建新框架表或等价的无破坏性初始对象。
  - `EXPLICIT`：在已有表上执行在线结构变更（例如在 MySQL 8.0+ 或 PostgreSQL 14+ 上在线创建工作流 `V002` 索引）。
  - `MANUAL_ONLY`：需要 DBA 评审的结构或约束变更，JFoundry 永不自动执行。

当应用引入 `jfoundry-schema-migrator-jdbc` 时，迁移模式决定允许自动执行哪些步骤：

| 模式 | 允许自动执行的步骤 | 行为说明 |
|---|---|---|
| `MANUAL`（默认） | 无（严格只读） | 读取现有数据库元数据，输出可操作报告与 DBA SQL 计划；存在未满足的 `REQUIRED` 项（或严格模式下的 `RECOMMENDED` 项）时阻断启动。 |
| `AUTO_SAFE` | 仅 `SAFE` | 仅自动执行安全的初始建表；延后 `EXPLICIT` 与 `MANUAL_ONLY` 步骤。 |
| `AUTO` | `SAFE` 与 `EXPLICIT` | 自动执行初始建表及受支持的在线 DDL；`MANUAL_ONLY` 仍交由 DBA 人工处理。 |

通过 `jfoundry.schema.capabilities.<capability>.*` 配置的按能力覆盖**只能收紧、不能放宽**全局策略
（例如全局为 `AUTO` 时将某项能力收紧为 `MANUAL`，或单独开启 `fail-on-recommended=true`）。试图放宽全局策略会在启动期立即报错。

## 统一表前缀

所有框架 JDBC 存储能力（`workflow`、`outbox`、`inbox`、`idempotency` 以及 `schema_history`）统一共用单一配置项
`jfoundry.schema.table-prefix`（默认 `jfoundry_`），不再支持按能力分别配置表前缀或覆盖完整物理表名，避免同一应用内不同能力使用不一致前缀。
配置已移除的 `jfoundry.{workflow,outbox,inbox,idempotency}.table-prefix` 会在启动期直接报错。

合法前缀须匹配 `(?:[A-Za-z_][A-Za-z_0-9]{0,29})?`（空字符串或最长 30 字符的 ASCII 标识符）。
各项存储及其迁移历史表均从该前缀派生（如 `<prefix>outbox_message`、`<prefix>inbox_message`、
`<prefix>idempotency_record`、`<prefix>workflow*` 以及 `<prefix>schema_history`）。

## 在线 DDL 基线、互斥锁与共存

自动迁移执行器（`jfoundry-schema-migrator-jdbc`）仅对以下官方基线执行在线 DDL：

- **MySQL 8.0+**（InnoDB 在线索引创建：`ALGORITHM=INPLACE, LOCK=NONE`）
- **PostgreSQL 14+**（非事务性 `CREATE INDEX CONCURRENTLY` 并校验 `pg_index.indisvalid`）

不受支持的数据库版本或方言（含 H2）绝不会静默降级为锁表 DDL，对应步骤会被延后或阻断以供人工执行。

执行自动迁移时，`JdbcSchemaMigrator` 会：

1. 在目标数据库命名空间与前缀范围内获取数据库级咨询锁（PostgreSQL 使用 `pg_advisory_lock`，MySQL 使用 `GET_LOCK`），并遵循锁超时上限。
2. 持锁后重新检查实时元数据并重算计划，保证多实例并发启动时每一步至多执行一次。
3. 比对 `<prefix>schema_history` 中的脚本校验和，拒绝已执行脚本发生漂移。
4. 在独立连接上逐项执行步骤、校验后置条件并写入历史记录，随后执行最终只读复检，通过后才放行后台 worker 启动。

框架迁移可与应用自有的 Flyway、Liquibase 或手工 SQL 共存：结构检查按实际结构等价性（表、列、主键、唯一约束与有效索引）判断，
不强依赖框架迁移历史表。

## 配置项

Spring Boot（`SchemaProperties`）、Quarkus（`QuarkusSchemaConfig`）与 Helidon MP（`HelidonSchemaConfig`）
提供一致的配置键，并在启动期对非法值与未知键快速失败：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `jfoundry.schema.table-prefix` | `jfoundry_` | 所有框架表统一使用的 SQL 表前缀（`<prefix>workflow*`、`<prefix>outbox_message`、`<prefix>inbox_message`、`<prefix>idempotency_record`、`<prefix>schema_history`）。 |
| `jfoundry.schema.migration.mode` | `MANUAL` | 全局迁移模式：`MANUAL`、`AUTO_SAFE` 或 `AUTO`。 |
| `jfoundry.schema.validation.fail-on-recommended` | `false` | 缺失 `RECOMMENDED` 项时是否阻断启动。 |
| `jfoundry.schema.lock-timeout` | `30s` | 获取数据库迁移咨询锁的最大等待时长。 |
| `jfoundry.schema.statement-timeout` | `120s` | 自动迁移单条 DDL 语句的最大执行时长。 |
| `jfoundry.schema.capabilities.<cap>.migration.mode` | 全局模式 | 按能力覆盖迁移模式（`workflow`、`outbox`、`inbox`、`idempotency`），仅允许收紧。 |
| `jfoundry.schema.capabilities.<cap>.validation.fail-on-recommended` | 全局设置 | 按能力覆盖推荐项严格程度，仅允许收紧。 |

在 Spring Boot 中，`SchemaAutoConfiguration` 会通过 `@DependsOnDatabaseInitialization` 将校验排在
`DataSource`、Flyway、Liquibase 与 Spring SQL 初始化之后，并早于工作流与 Outbox 后台 worker 启动。
存在 `spring-boot-health` 或 `micrometer-core` 时，还会自动注册 `jfoundrySchema` `HealthIndicator` 以及
低基数指标（`jfoundry.schema.status` 与 `jfoundry.schema.findings`）。

在 Quarkus 与 Helidon MP 中，引入任意 JPA 存储模块（`jfoundry-{workflow,outbox,inbox,idempotency}-jpa-*`）
都会自动启用启动期只读校验，并向 CDI 暴露 `SchemaStatusRegistry` 供应用查询当前结构状态。

## CI 只读检查与 DBA 计划导出

应用与发布流水线可在无 DDL 权限账号下调用运行时无关 Java API 完成只读检查，并导出文本报告、JSON 报告或 DBA 可评审 SQL：

```java
SchemaManager manager = new SchemaManager();
SchemaManager.ExecutionOutcome outcome = manager.run(
        dataSource,
        SchemaTarget.of(SchemaCapabilities.WORKFLOW, "jfoundry_"),
        WorkflowSchemaContract.definition(),
        SchemaPolicy.defaults(),
        null);

String textReport = SchemaReportRenderer.renderText(
        outcome.report(), outcome.plan(), outcome.verification());
String jsonReport = SchemaReportRenderer.renderJson(
        outcome.report(), outcome.plan(), outcome.verification());
String dbaSql = SchemaReportRenderer.renderDbaSql(
        outcome.report(), outcome.plan());
```

可复制的全量建表模板与不可变增量脚本统一随各能力的 `jfoundry-{workflow,outbox,inbox,idempotency}-jdbc` JAR 分发在
`jfoundry/sql/{capability}/{database}/`（及 `migrations/` 子目录，如
`jfoundry/sql/workflow/{mysql,postgresql}/migrations/V002__add_workflow_task_indexes.sql`）。
