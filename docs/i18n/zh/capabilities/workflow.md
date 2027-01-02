# 内嵌工作流引擎

## 引入和装配

通过 JFoundry 的依赖管理统一工作流模块版本。将旧的 `jfoundry-domain` 依赖替换为 `jfoundry-domain-core`。
直接使用状态机时引入 `jfoundry-statemachine-core`。领域模型位于 `jfoundry-workflow-core`，
执行编排位于 `jfoundry-workflow-engine`。存储位于 `jfoundry-workflow-jdbc`，复用业务事务连接。
应用通过自己的迁移工具安装 `jfoundry/sql/workflow/{mysql,postgresql}/create_workflow.sql`
中的五张表。若从 2.0.0 升级且尚缺任务调度/租约/超时索引，可执行不可变增量脚本
`jfoundry/sql/workflow/{mysql,postgresql}/migrations/V002__add_workflow_task_indexes.sql`，
或按[框架表结构管理](../persistence/schema-management.md)显式授权在线迁移。各应用独占表，默认前缀为 `jfoundry_`。
启动期只读结构校验会在工作流 worker 开始轮询前完成。

Spring Boot 应用可选 `jfoundry-workflow-jpa-spring-boot-starter` 或
`jfoundry-workflow-mybatis-plus-spring-boot-starter`。Quarkus 使用 `jfoundry-workflow-jpa-quarkus-runtime`，
Helidon MP 使用 `jfoundry-workflow-jpa-helidon`。事务执行器与存储须使用同一事务资源。
Helidon 的 JPA 与 JTA 组合只在 JVM 上验证，原生镜像限制见上游问题 #8863。

将稳定的处理器编码集中注册成一个 `Handlers` 实例，通过 `engine.submit(definition)` 提交计划。

```java
var tenant = ContextKey.longKey("tenant");
var handlers = new Handlers();
handlers.register("prepare", execution -> TaskResult.success().output(tenant, 42L));
handlers.register("send", execution -> {
    long id = execution.context().require(tenant);
    return TaskResult.await("service", Long.toString(id), Duration.ofMinutes(5));
});
var definition = new WorkflowDefinition("example", WorkflowDefinition.sequence("root",
        WorkflowDefinition.task("first", "prepare"),
        WorkflowDefinition.task("second", "send")), 1);
```

设置 `jfoundry.workflow.worker.enabled=true` 开启调度。默认本地容量为 4，轮询间隔为 `PT1S`，
租约为 `PT1M`。可调整 `jfoundry.workflow.worker.capacity`、`jfoundry.workflow.worker.interval` 与
`jfoundry.workflow.lease`；框架表前缀统一通过 `jfoundry.schema.table-prefix`（默认 `jfoundry_`）配置。
Spring Boot（`WorkflowProperties`）、Quarkus（`QuarkusWorkflowConfig`）与 Helidon MP
（`HelidonWorkflowConfig`）均在启动期执行快速失败校验：非法值（如非正 `lease`、`worker.capacity < 1`、`worker.interval < 1ms`）
以及 `jfoundry.workflow.*` 下的未知键或扁平误配键（如 `jfoundry.workflow.worker-enabled` 或已移除的 `jfoundry.workflow.table-prefix`）
都会在启动期直接报错，避免静默回退到默认值。表前缀与迁移脚本须一致。
滚动升级时保留在途计划的处理器与编解码器。节点跳过不认识的编码，可通过 `unavailableHandlers` 诊断。

## 事务和恢复

业务权限、目标选择、操作人、远端核实和展示由业务应用负责。适配器将冻结的计划转换为串并行定义。
通过显式编解码器和命名上下文键避免反射推断。使用当前任务上下文保存检查点，在不可逆操作前调用
`requireCurrent()`。仅凭检查点无法证明远端已提交。

共享数据库事务的短同步任务可使用 `LOCAL`，业务写、成功结算和事务内事件一起回滚。
默认的 `INDEPENDENT` 任务在领取事务之外运行。结果未知时须先核实，重放需要明确的安全依据。
可选的 Outbox 负责可靠投递，无法保证任意远端操作与本地提交的原子性。

首次领取前可以撤回，流程失败后可以放弃或恢复。异步等待期间流程保持运行并释放容量。
调用方轮询或接收回调，根据尝试标识和观察到的外部引用发送信号。早到信号需要重投，
相同结果可忽略，过期信号须拒绝。等待时长为零表示无限期。核实远端仍在执行后使用
`STILL_RUNNING` 接续观察，确认完成用 `CONFIRMED_COMPLETED` 补记，确认回滚用
`CONFIRMED_NOT_EXECUTED` 重试。已成功项和历史尝试保留。
