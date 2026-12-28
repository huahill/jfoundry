# 能力目录

先按业务所需能力选择 JFoundry，再选择对应运行时的接入依赖。下表列出的都是使用方依赖。领域、应用、架构和框架无关适配器模块由使用方直接选择；运行时专属装配通过对应运行时入口选择。

每个应用都应按[接入指南](../integration/getting-started.md)导入 `jfoundry-dependencies` 与对应运行时 BOM。矩阵给出下一步应添加的依赖；详细指南会说明所需的配套模块、存储、传输方式和配置。

| 能力 | 适用场景 | Spring Boot | Quarkus | Helidon MP | 指南 |
|---|---|---|---|---|---|
| 领域建模 | 业务模型需要聚合、值对象、领域事件与显式不变量。 | `jfoundry-domain-core` | `jfoundry-domain-core` | `jfoundry-domain-core` | [建模](../modeling/index.md) |
| 应用服务 | 用例需要清晰的应用边界；仅在需要时添加 CQRS、事务或领域事件模块。 | `jfoundry-application-core` | `jfoundry-application-core` | `jfoundry-application-core` | [接入指南](../integration/getting-started.md) |
| 工作流 | 使用内嵌引擎编排持久化任务和外部等待。 | `jfoundry-workflow-jpa-spring-boot-starter` 或 `jfoundry-workflow-mybatis-plus-spring-boot-starter` | `jfoundry-workflow-jpa-quarkus-runtime` | `jfoundry-workflow-jpa-helidon` | [工作流](workflow.md) |
| 可执行架构规则 | 项目需要可复用的 ArchUnit 检查来约束 Hexagonal 或 Onion 边界。 | `jfoundry-test-support`（测试范围） | `jfoundry-test-support`（测试范围） | `jfoundry-test-support`（测试范围） | [ArchUnit 架构规则](../framework/archunit-rules.md) |
| 应用事务 | 用例需要运行时事务边界。 | `jfoundry-transaction-spring-boot-starter` | `jfoundry-transaction-quarkus-runtime` | `jfoundry-transaction-helidon` | [应用事务](application-transactions.md) |
| 领域事件派发 | 模型需要记录显式业务事实，并在进程内处理。 | `jfoundry-domain-event-spring-boot-starter` | `jfoundry-domain-event-quarkus-runtime` | `jfoundry-domain-event-helidon` | [领域事件](../modeling/domain-event.md) |
| 聚合持久化 | 聚合需要 JPA 或 MyBatis-Plus 持久化，同时不把 Repository 变为通用查询接口。 | `jfoundry-persistence-jpa-spring-boot-starter` 或 `jfoundry-persistence-mybatis-plus-spring-boot-starter` | `jfoundry-persistence-jpa-quarkus-runtime` | `jfoundry-persistence-jpa-helidon` | [聚合持久化](aggregate-persistence.md) |
| Web 与 REST Client | HTTP API 需要 RFC 9457 问题响应或安全的入站/出站诊断日志。 | `jfoundry-webmvc-spring-boot-starter` 或 `jfoundry-restclient-spring-boot-starter` | `jfoundry-web-quarkus-runtime` 或 `jfoundry-restclient-quarkus-runtime` | `jfoundry-web-helidon` 或 `jfoundry-restclient-helidon` | [Web](web.md) |
| 请求关联 | HTTP 应用需要统一的 `X-Request-Id`、请求上下文和日志关联。 | 与 Web MVC 入口一起选择 | 与 Web 入口一起选择 | 与 Web 入口一起选择 | [请求关联](request-correlation.md) |
| 直接消息投递 | 应用需要发布到消息代理，但不需要可靠的 Outbox 记录。 | `jfoundry-messaging-spring-boot-starter` 加一个消息代理启动器 | `jfoundry-messaging-kafka-quarkus-runtime` 或 `jfoundry-messaging-rabbitmq-quarkus-runtime` | `jfoundry-messaging-kafka-helidon` 或 `jfoundry-messaging-rabbitmq-helidon` | [消息传输](message-delivery.md) |
| 可靠消息 | 消息必须事务性记录、延后派发或被幂等处理。 | Outbox 能力加显式选择的存储与发送器，或 Inbox 能力加存储 | `jfoundry-outbox-quarkus-runtime` 或 `jfoundry-inbox-jpa-quarkus-runtime` | `jfoundry-outbox-helidon` 或 `jfoundry-inbox-jpa-helidon` | [可靠消息：Outbox 与 Inbox](reliable-messaging.md) |
| 命令幂等与重放 | 写命令需要基于指纹的本地事务幂等回放（模式 A）或事务外远端副作用守卫与对账（模式 B）。 | `jfoundry-idempotency-jpa-spring-boot-starter` 或 `jfoundry-idempotency-mybatis-plus-spring-boot-starter` | `jfoundry-idempotency-jpa-quarkus-runtime` | `jfoundry-idempotency-jpa-helidon` | [命令幂等与故障重放](idempotency.md) |
| 框架表结构管理 | 启用框架 JDBC 存储时需要启动期只读表结构校验（默认）及可选纯 JDBC 在线 DDL 迁移。 | 随 JDBC 存储启动器自动引入（`jfoundry-schema-spring-boot-autoconfigure`）；可选 `jfoundry-schema-migrator-jdbc` | 随 JPA 存储扩展自动引入（`jfoundry-schema-quarkus-runtime`）；可选 `jfoundry-schema-migrator-jdbc` | 随 JPA 存储适配器自动引入（`jfoundry-schema-helidon`）；可选 `jfoundry-schema-migrator-jdbc` | [框架表结构管理](../persistence/schema-management.md) |
| 领域事件到 Outbox | 选定领域事件必须成为可靠的跨进程集成消息。 | `jfoundry-domain-event-outbox-spring-boot-starter` | `jfoundry-domain-event-outbox-quarkus-runtime` | `jfoundry-domain-event-outbox-helidon` | [可靠消息：Outbox 与 Inbox](reliable-messaging.md) |
| 分布式锁 | 数据库约束与幂等仍不足时，用例需要跨实例协调。 | `jfoundry-lock-redisson-spring-boot-starter` | `jfoundry-lock-redisson-quarkus-runtime` | `jfoundry-lock-redisson-helidon` | [分布式锁](distributed-locks.md) |
| 可观测性 | 框架操作需要受限维度的指标与追踪，且不能暴露业务标识。 | `jfoundry-observability-spring-boot-starter` | `jfoundry-observability-otel` | `jfoundry-observability-otel` | [可观测性](observability.md) |

“暂未提供”表示 JFoundry 当前没有发布该运行时的装配模块。应用仍可围绕框架无关契约实现自己的外层适配器；这不构成隐含的支持声明。

## 选择规则

- 只选择业务用例实际需要的能力入口。基础运行时集成不会隐式引入持久化、消息代理、Outbox、Inbox、锁或调度。
- 某项能力可能需要显式选择配套项。例如 Outbox 运行时还需要选定存储和真实 `MessageSender`；持久化入口还需要应用的数据源与迁移。
- 运行时指南用于查询运行时专属配置与替换规则，不是选择能力的主目录。
- 在将某个运行时与能力组合视为生产支持前，先查看[采用就绪度与已验证范围](../integration/adoption-readiness.md)。
