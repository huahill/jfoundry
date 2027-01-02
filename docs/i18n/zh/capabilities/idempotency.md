# 命令幂等与故障重放

`jfoundry-idempotency-core` 为应用层写操作提供显式的命令幂等与故障重放守卫，同时覆盖纯本地数据库事务写（**模式 A**）与含外部远端副作用写（**模式 B**）。

## 引入和装配

通过 `jfoundry-dependencies` 与对应运行时 BOM（`jfoundry-spring-boot-dependencies`、`jfoundry-quarkus-dependencies` 或 `jfoundry-helidon-dependencies`）对齐版本：

- 核心契约与 `IdempotencyExecutor`：`jfoundry-idempotency-core`
- 复用业务事务连接的框架无关 JDBC 存储：`jfoundry-idempotency-jdbc`
- Spring Boot 启动器：
  - `jfoundry-idempotency-spring-boot-starter`（核心与自动装配，由应用提供 `IdempotencyStore`）
  - `jfoundry-idempotency-jpa-spring-boot-starter`（在 JPA 事务连接上装配 JDBC 存储）
  - `jfoundry-idempotency-mybatis-plus-spring-boot-starter`（在 MyBatis-Plus 事务连接上装配 JDBC 存储）
- Quarkus 扩展：`jfoundry-idempotency-jpa-quarkus-runtime`（配套构建期模块 `jfoundry-idempotency-jpa-quarkus-deployment`）
- Helidon MP 适配器：`jfoundry-idempotency-jpa-helidon`（JPA 与 JTA 组合在 JVM 上验证，原生镜像限制见上游问题 #8863）

JFoundry 默认在启动期以只读方式校验 `<prefix>idempotency_record` 表、主键及 `(scope, idempotency_key)`
唯一约束（默认 `MANUAL` 模式，无需 DDL 权限）。请将对应数据库的 DDL 模板复制到应用的迁移脚本中执行，
或按[框架表结构管理](../persistence/schema-management.md)显式引入 `jfoundry-schema-migrator-jdbc`：

- `jfoundry/sql/idempotency/mysql/create_idempotency_record.sql`
- `jfoundry/sql/idempotency/postgresql/create_idempotency_record.sql`

表结构在 `(scope, idempotency_key)` 上建立联合唯一约束。

## 模式 A：纯本地事务写

当命令只涉及本地数据库写操作（聚合修改、发起 Workflow、写 Outbox）时，使用 `IdempotencyExecutor.executeLocal(...)` 或 `executeLocalVoid(...)`。

1. 在当前业务事务（`TransactionPropagation.REQUIRED`）内执行，与业务表共享同一个数据库连接。
2. 原子检查或占位 `(scope, idempotency_key)` 并校验规范化 SHA-256 `CommandFingerprint`。
3. 同键异指纹抛出 `IdempotencyConflictException`。
4. 已 `COMPLETED` 的记录直接反序列化轻量 JSON 结果摘要返回，绝不依赖 Java 原生序列化对象图，不重复执行业务逻辑。
5. 首次执行时，业务写与 `COMPLETED` 结果摘要在同一事务内联合提交或联合回滚。

```java
CommandFingerprint fingerprint = CommandFingerprint.sha256(
        command.projectId(), command.environmentId(), command.displayName(), command.requestedBy());
IdempotencyRequest request = IdempotencyRequest.of(
        "ci.environment.update", command.idempotencyKey(), fingerprint);

UpdateEnvironmentResult result = idempotency.executeLocal(
        request, UpdateEnvironmentResult.class, () -> updateInternal(command));
```

## 模式 B：外部远端副作用写

当命令需要调用外部 HTTP 或 RPC 服务时，使用 `IdempotencyExecutor.executeRemote(...)` 或 `executeRemoteVoid(...)`。**严禁将外部远端调用包进本地数据库事务。**

1. **事务 1（`REQUIRES_NEW`）**：原子落 `IN_PROGRESS` 占位并记录围栏 `claim_token` 与租约截止时间（`lease_expires_at`）。租约有效期内并发重入抛出 `IdempotencyInProgressException`。
2. **事务外（`NOT_SUPPORTED`）**：执行远端副作用调用。
3. **事务 2（`REQUIRES_NEW`）**：按围栏令牌结算状态：
   - `COMPLETED`：持久化轻量 JSON 结果摘要供重放。
   - `FAILED_RETRYABLE`：仅当通过 `RemoteExecutionOptions.retryableIf(...)` 或 `RemoteExecutionResult.retryableFailure(...)` 明确确认远端未生效时才标记为可重试，允许同键重试。
   - `OUTCOME_UNKNOWN`：超时、5xx、未分类异常或崩溃导致租约过期时的默认保守状态，拒绝盲目自动重放并抛出 `IdempotencyOutcomeUnknownException`。

可通过 `RemoteExecutionOptions.reconciler(...)` 挂接可选的 `IdempotencyReconciler` 业务对账钩子，在数据库事务外核实远端状态并返回 `ConfirmedCompleted`、`ConfirmedNotExecuted` 或 `StillUnknown`。

## 配置与 Problem Details 映射

Spring Boot 通过 `@Validated` 且 `ignoreUnknownFields = false` 的 `IdempotencyProperties` 绑定 `jfoundry.idempotency.*`，
Quarkus 通过 SmallRye `@ConfigMapping`（`QuarkusIdempotencyConfig`）绑定，Helidon MP 通过 `HelidonIdempotencyConfig`
在启动期校验。三个运行时均对非法值以及 `jfoundry.idempotency.*` 下的未知键或扁平误配键执行快速失败：

| 配置键 | 默认值 | 校验规则 |
|---|---|---|
| `jfoundry.schema.table-prefix` | `jfoundry_` | 框架统一表前缀，匹配 `(?:[A-Za-z_][A-Za-z_0-9]{0,29})?`（派生 `<prefix>idempotency_record`） |
| `jfoundry.idempotency.default-lease` | `60s` | 正时长 |
| `jfoundry.idempotency.default-retention` | `7d` | 正时长 |

引入 `jfoundry-web` 及对应运行时 Web 模块（`jfoundry-webmvc-spring-boot-starter`、`jfoundry-web-quarkus-runtime` 或 `jfoundry-web-helidon`）时，三个运行时均输出一致的 RFC 9457 Problem Details：

| 异常类型 | HTTP 状态码 | Problem Type | 关键扩展字段 |
|---|---|---|---|
| `IdempotencyConflictException` | `409` | `urn:jfoundry:problem:idempotency-conflict` | `code=idempotency.key-conflict`、`replayable=false` |
| `IdempotencyInProgressException` | `409` | `urn:jfoundry:problem:idempotency-in-progress` | `code=idempotency.in-progress`、`inProgress=true`、`replayable=false` |
| `IdempotencyOutcomeUnknownException` | `409` | `urn:jfoundry:problem:idempotency-outcome-unknown` | `code=idempotency.outcome-unknown`、`replayable=false`、`reconciliationRequired=true` |

应用可通过定时任务调用 `idempotency.purgeExpired(batchSize)` 批量清理过期的 `COMPLETED` 与 `FAILED_RETRYABLE` 记录；`IN_PROGRESS` 与 `OUTCOME_UNKNOWN` 记录不会被自动清理。
