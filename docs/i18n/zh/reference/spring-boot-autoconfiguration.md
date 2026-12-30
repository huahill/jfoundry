# Spring Boot 自动配置总览

本文是 Spring Boot 入口、配置项和 Bean 装配条件的查询材料。行为契约请先看[能力页](../capabilities/aggregate-persistence.md)，技术相关配置请看[实现指南](../runtimes/spring-boot.md)。

## 启动器入口

| 启动器 | 引入能力 | 不会引入 |
|---------|----------|----------|
| `jfoundry-spring-boot-starter` | jfoundry 能力启动器的最小 Spring Boot 基线 | 事务集成、Outbox、Inbox、持久化、消息代理客户端 |
| `jfoundry-transaction-spring-boot-starter` | Spring `TransactionRunner` 集成 | 事务管理器；它只适配 Spring Boot 或应用已经提供的管理器 |
| `jfoundry-observability-spring-boot-starter` | 对符合条件的 Outbox、Inbox 和锁操作进行 Micrometer Observation | 遥测 exporter、collector 或直接 OpenTelemetry 装饰器 |
| `jfoundry-lock-redisson-spring-boot-starter` | 分布式锁核心、Spring `@DistributedLock` 拦截、Redisson 适配器、Redisson Spring Boot 启动器 | Outbox、Inbox、消息代理投递 |
| `jfoundry-domain-event-spring-boot-starter` | 领域事件派发，包括通过 Spring `ApplicationEventPublisher` 发布 | Outbox 持久化或消息代理投递 |
| `jfoundry-restclient-spring-boot-starter` | 出站 Spring `RestClient` 支持与可配置 HTTP 日志 | 入站 Web MVC ProblemDetail 处理 |
| `jfoundry-messaging-spring-boot-starter` | 消息 SPI、Jackson 消息载荷序列化器和 Spring 消息运行时 | 任意 `MessageSender` 或消息代理客户端 |
| `jfoundry-messaging-kafka-spring-boot-starter` | Kafka `MessageSender` 适配器，在 Boot 创建 `KafkaOperations` 后选择 | Outbox 存储 |
| `jfoundry-messaging-rabbitmq-spring-boot-starter` | RabbitMQ `MessageSender` 适配器 | Outbox 存储 |
| `jfoundry-messaging-rocketmq-spring-boot-starter` | RocketMQ `MessageSender` 适配器 | Outbox 存储 |
| `jfoundry-outbox-spring-boot-starter` | 通用 Outbox 核心、`OutboxTemplate` 和 JDK 派发 worker | 领域事件、Outbox 表存储 |
| `jfoundry-domain-event-outbox-spring-boot-starter` | 领域事件、通用 Outbox、持久化桥接层和领域事件到 Outbox 自动配置 | — |
| `jfoundry-outbox-mybatis-plus-spring-boot-starter` | Outbox 能力与 复用 MyBatis-Plus 连接的 JDBC Outbox 存储 | 数据库迁移执行 |
| `jfoundry-outbox-jpa-spring-boot-starter` | Outbox 能力与 复用 JPA 连接的 JDBC Outbox 存储 | 数据库迁移执行 |
| `jfoundry-inbox-spring-boot-starter` | Inbox 核心、`InboxTemplate` | Inbox 表存储 |
| `jfoundry-inbox-mybatis-plus-spring-boot-starter` | 复用 MyBatis-Plus 连接的 JDBC Inbox 存储 | 数据库迁移执行 |
| `jfoundry-inbox-jpa-spring-boot-starter` | 复用 JPA 连接的 JDBC Inbox 存储 | 数据库迁移执行，以及 PostgreSQL、MySQL 之外数据库的内置领取支持 |
| `jfoundry-persistence-mybatis-plus-spring-boot-starter` | 业务 MyBatis-Plus 持久化入口：基础自动配置、共享持久化运行时支持、MyBatis-Plus Boot 启动器和默认技术审计处理器 | Outbox/Inbox 存储 |
| `jfoundry-persistence-jpa-spring-boot-starter` | 每个聚合一个由 JPA 管理的实体图的 jfoundry JPA 适配器、共享 Spring 事务持久化上下文、Spring Boot JPA 运行时 | 对分离聚合执行合并、手动多表或多实体图同步算法、Outbox 和 Inbox 存储 |
| `jfoundry-webmvc-spring-boot-starter` | Web MVC `ProblemDetail` 异常响应与默认关闭的入站 Servlet HTTP 日志 | 消息、Outbox、Inbox、出站 `RestClient` 支持 |

## 配置项

| 配置项 | 默认值 | 作用 |
|--------|--------|------|
| `jfoundry.lock.annotation.enabled` | `true` | 当存在 `DistributedLockClient` Bean 时，开启 `@DistributedLock` advisor。 |
| `jfoundry.domain.event.dispatch.outbox.enabled` | `false` | 当存在 `DomainEventOutboxRecorder` Bean 时，开启 Outbox 领域事件派发。 |
| `jfoundry.outbox.table-prefix` | `jfoundry_` | JDBC Outbox 表前缀（派生 `<prefix>outbox_event`）；替代已移除的 `jfoundry.outbox.table-name`。 |
| `jfoundry.inbox.table-prefix` | `jfoundry_` | JDBC Inbox 表前缀（派生 `<prefix>inbox_message`）。 |
| `jfoundry.idempotency.table-prefix` | `jfoundry_` | JDBC 幂等表前缀（派生 `<prefix>idempotency_record`）。 |
| `jfoundry.schema.migration.mode` | `MANUAL` | 全局框架表结构模式：`MANUAL`（只读）、`AUTO_SAFE` 或 `AUTO`（自动执行需显式引入 `jfoundry-schema-migrator-jdbc`）。 |
| `jfoundry.schema.validation.fail-on-recommended` | `false` | 缺失 `RECOMMENDED` 结构项（如工作流 `V002` 任务索引）时是否阻断启动。 |
| `jfoundry.schema.lock.timeout` | `30s` | 自动迁移获取数据库咨询锁的最大等待时长。 |
| `jfoundry.schema.capabilities.<cap>.migration.mode` | 全局模式 | 按能力（`workflow`、`outbox`、`inbox`、`idempotency`）仅收紧覆盖迁移模式。 |
| `jfoundry.schema.capabilities.<cap>.validation.fail-on-recommended` | 全局设置 | 按能力仅收紧覆盖推荐项严格程度。 |
| `jfoundry.web.rest-client.logging.level` | `NONE` | 为 Spring Boot 管理的出站 `RestClient.Builder` 选择 `NONE`、`BASIC`、`HEADERS` 或 `FULL` 日志级别。 |
| `jfoundry.web.rest-client.logging.format` | `HUMAN` | 为出站 `RestClient` 日志选择 `HUMAN`（Feign 风格：`-->` 请求、`<--` 响应，body 仍一行，并以 `END HTTP` 收尾）或 `INLINE` 单行 `key=value` 事件。 |
| `jfoundry.web.rest-client.logging.included-headers` | `accept`、`authorization`、`content-type`、`content-length`、`location`、`x-request-id` | `HEADERS` 或 `FULL` 时出站 `RestClient` 日志包含的 header 名；配置列表会替换默认值。使用 `*` 可在脱敏后输出全部 header。 |
| `jfoundry.web.mvc.logging.level` | `NONE` | 为入站 Servlet HTTP 日志选择 `NONE`、`BASIC`、`HEADERS` 或 `FULL`；启用后的事件以 `INFO` 输出。 |
| `jfoundry.web.mvc.logging.format` | `HUMAN` | 为入站 Servlet HTTP 日志选择 `HUMAN`（Feign 风格：`-->` 请求、`<--` 响应，body 仍一行，并以 `END HTTP` 收尾）或 `INLINE` 单行 `key=value` 事件。 |
| `jfoundry.web.mvc.logging.excluded-paths` | `/actuator/health/**` | 从入站 Servlet HTTP 日志中排除的 Ant 风格应用内路径；配置列表会替换默认值。 |
| `jfoundry.web.mvc.logging.included-headers` | `accept`、`authorization`、`content-type`、`content-length`、`location`、`x-request-id` | `HEADERS` 或 `FULL` 时入站 Servlet HTTP 日志包含的 header 名；配置列表会替换默认值。使用 `*` 可在脱敏后输出全部 header。 |
| `jfoundry.outbox.dispatcher.enabled` | `true` | 当前进程是否运行 JDK Outbox worker（派发、恢复、清理）。仅记录进程设为 `false`。 |
| `jfoundry.outbox.dispatcher.interval` | `5s` | Outbox 派发固定延迟间隔。 |
| `jfoundry.outbox.dispatcher.batch-size` | `50` | 每次派发最多领取的记录数。 |
| `jfoundry.outbox.dispatcher.max-retries` | `5` | 进入死信前最大派发尝试次数。 |
| `jfoundry.outbox.dispatcher.backoff-base` | `1s` | 初始重试退避。 |
| `jfoundry.outbox.dispatcher.backoff-max` | `5m` | 最大重试退避。 |
| `jfoundry.outbox.recovery.interval` | `60s` | 恢复任务间隔。 |
| `jfoundry.outbox.recovery.stuck-timeout` | `5m` | `DISPATCHING` 记录超过该时间后视为卡住。 |
| `jfoundry.outbox.cleanup.interval` | `24h` | 清理任务间隔。 |
| `jfoundry.outbox.cleanup.published-retention-days` | `7` | `PUBLISHED` 记录保留天数。 |
| `jfoundry.outbox.cleanup.dead-lettered-retention-days` | `30` | `DEAD_LETTERED` 记录保留天数。 |
| `jfoundry.outbox.cleanup.batch-size` | `1000` | 每批最多删除记录数。 |

`DomainEventOutboxRecorderAutoConfiguration`（来自显式的领域事件 Outbox 自动配置模块）会将应用提供的全部 `DomainEventExternalizer<?>`
Bean 注入默认记录器。应用通常只需提供这些映射，无需替换 `DomainEventOutboxRecorder`；自定义记录器仍表示显式的完整替换。

## 自动配置条件

| 自动配置 | 注册 Bean | 主要条件 |
|----------|-----------|----------|
| `TransactionRunnerAutoConfiguration` | `SpringTransactionRunner` | 存在 `TransactionRunner` 与 `TransactionTemplate`，Spring Boot 已配置 `PlatformTransactionManager`，且没有已有 `TransactionRunner`。 |
| `DistributedLockAutoConfiguration` | `LockExecutor`、可选 Redisson `DistributedLockClient`、可选 `@DistributedLock` 顾问 | 存在 `jfoundry-lock-core`。Redisson 适配器需要 `RedissonClient`；注解顾问需要 `DistributedLockClient` 且开启注解支持。 |
| `MicrometerObservationAutoConfiguration` | 原始 JFoundry 操作 Bean 的 Micrometer 顾问 | 存在 `ObservationRegistry`（使用可观测性启动器时由 Actuator 提供）；存在 Micrometer Observation、Spring AOP，以及至少一个符合条件的 Outbox、Inbox 或锁操作 Bean。 |
| `DomainEventPersistenceAutoConfiguration` | 可选持久化桥接层注入器 | 类路径中存在 `DomainEventContext`、`AggregatePersistenceObserverAware` 和 `DomainEventAggregatePersistenceObserver`，即显式桥接层存在。 |
| `PersistenceFailureAutoConfiguration` | 默认 Spring `PersistenceFailureTranslator` 与 Repository 注入器 | 存在 `AbstractAggregateRepository`、Spring 数据访问异常和 `jfoundry-persistence-spring`；没有用户自定义翻译器。 |
| `AggregatePersistenceContextAutoConfiguration` | 事务绑定的 `AggregatePersistenceContext` 与感知型 Repository 注入器 | 存在持久化上下文 SPI、Spring 事务支持和 `jfoundry-persistence-spring`；没有用户自定义上下文。 |
| `AuditStampingAutoConfiguration` | UTC `Clock`、空的 `AuditActorProvider` 与 `AuditStamping` | 存在 `jfoundry-persistence-core`；应用 `Clock`、操作者提供器或审计服务优先。 |
| `MybatisPlusAuditAutoConfiguration` | `MybatisPlusAuditMetaObjectHandler` | 存在 MyBatis-Plus 和 JFoundry MyBatis-Plus 适配器、可用的 `AuditStamping`，且没有应用 `MetaObjectHandler`。 |
| `DomainEventDispatchAutoConfiguration` | `DomainEventScope`、`DomainEventContext`、派发拦截器、Spring 事件派发器 | 应用服务和派发器类型存在；配置项允许对应路径。 |
| `OutboxTemplateAutoConfiguration` | `PayloadSerializer`、`OutboxTemplate` | Jackson、Outbox 存储可用，且没有用户自定义替代 Bean。 |
| `DomainEventOutboxRecorderAutoConfiguration` | 外部化解析器、`DomainEventOutboxRecorder`、可选领域事件 Outbox 派发器 | 选择了显式领域事件 Outbox 自动配置，且所需的 Outbox 存储与序列化器依赖可用；没有用户自定义替代 Bean。 |
| `KafkaMessageSenderAutoConfiguration` | `SpringKafkaMessageSender` | 存在 `KafkaOperations` 类和 Bean；没有已有 `MessageSender`。 |
| `RabbitMessageSenderAutoConfiguration` | `SpringRabbitMessageSender` | 存在 `RabbitTemplate` 类和 `RabbitOperations` Bean；没有已有 `MessageSender`。 |
| `RocketMessageSenderAutoConfiguration` | `SpringRocketMessageSender` | 存在 RocketMQ 生产者类和 `MQProducer` Bean；没有已有 `MessageSender`。 |
| `MybatisPlusConnectionAutoConfiguration` | `JdbcConnectionAccess` | 存在唯一的 `SqlSessionFactory` 候选和适配器。 |
| `JpaConnectionAutoConfiguration` | `JdbcConnectionAccess` | 存在唯一的 `EntityManagerFactory` 候选和适配器，且未提供连接访问实现。 |
| `OutboxJdbcAutoConfiguration` | `JdbcOutboxMessageStore` | 存在对应 JDBC 构件和连接访问实现，且未自定义该存储。 |
| `InboxJdbcAutoConfiguration` | `JdbcInboxMessageStore` | 存在对应 JDBC 构件和连接访问实现，且未自定义该存储。 |
| `WorkflowJdbcAutoConfiguration` | `JdbcWorkflowStore` | 存在对应 JDBC 构件和连接访问实现，且未自定义该存储。 |
| `SchemaAutoConfiguration` | `SchemaManager`、`SchemaStatusRegistry`、`SchemaStartupVerifier`，可选 `JdbcSchemaMigrator`、`HealthIndicator` 与 Micrometer `MeterBinder` | 存在唯一候选 `DataSource` 且至少存在一个 `SchemaContractProvider` Bean；排在 `DataSource`、Flyway、Liquibase 与 Spring SQL 初始化之后、工作流与 Outbox worker 之前执行。 |
| `OutboxDispatcherAutoConfiguration` | `BackoffStrategy`、`OutboxDispatcher`、`DefaultOutboxMaintenance`、`JdkOutboxWorker` | 存在 Outbox 存储、消息发送器和 `TransactionRunner`。除非 `jfoundry.outbox.dispatcher.enabled=false`，否则会启动 worker。 |
| `InboxAutoConfiguration` | `InboxTemplate` | 类路径中存在 `InboxTemplate`，且存在 `InboxMessageStore` 和 `TransactionRunner` Bean。 |
| `WebMvcProblemDetailAutoConfiguration` | `ProblemDetailsExceptionHandler` | Servlet Web MVC 应用且处理器类存在；没有已有 JFoundry 处理器。它先于 Spring Boot Web MVC 自动配置运行，使 Boot 的通用问题详情处理器回退。 |
| `WebMvcHttpLoggingAutoConfiguration` | `FilterRegistrationBean<HttpLoggingFilter>`、`JfoundryWebMvcProperties` | Servlet 应用与 Filter API 存在，且应用未提供 `HttpLoggingFilter` 或对应注册。`NONE` 创建 disabled registration；启用后以 `HIGHEST_PRECEDENCE + 20` 覆盖 request、async、error 派发。健康检查与应用配置的路径会在创建日志状态或 body 捕获前跳过。 |
| `WebRestClientAutoConfiguration` | `RestClientCustomizer`、`JfoundryWebProperties` | Spring Boot `RestClient` 类和 `jfoundry-restclient-spring` 存在；customizer 将配置的日志级别应用到 Boot 管理的 builder。 |

## 说明

- Kafka 发送器自动配置在 Spring Boot 的 `KafkaAutoConfiguration` 之后执行，因此 jfoundry 评估
  发送器条件时可以看到 Boot 创建的 `KafkaOperations` Bean。
- jfoundry 不注册回退 `MessageSender`。启用 Outbox 投递前，应添加消息代理专用启动器或
  定义应用自己的 `MessageSender`。
- `TransactionRunnerAutoConfiguration` 在 Spring Boot 事务自动配置之后运行，确保其 Bean 条件评估前已经可以看到 JDBC、JPA 或 JTA 事务管理器。
- 事务是显式能力。Inbox 和 Outbox 启动器会引入事务启动器，因为其模板和派发器需要 `TransactionRunner`；基线启动器不会引入。
- 领域事件、分布式锁和可观测性启动器通过 `spring-boot-starter-aspectj` 使用 Spring Boot 标准 AOP
  自动配置。代理策略和 AOP 禁用行为遵循 Spring Boot 的 `spring.aop.*` 配置；jfoundry 不再注册自己的代理创建器。
- 消息启动器使用 Spring Boot 的 `spring-boot-starter-json`，它提供 Spring Boot 4 默认的 Jackson 3
  JSON 映射器。随 JFoundry 提供的序列化器和 jMolecules 集成使用
  `tools.jackson.databind.ObjectMapper`；Outbox 启动器通过消息启动器继承该能力。JFoundry 不支持
  Spring Boot 的 Jackson 2 兼容模块。
- 分布式锁是显式能力。默认 Spring Boot 启动器不会引入 Redisson。
- 入站与出站 HTTP 日志相互独立。两者都以 `INFO` 分类输出事件，移除 URI query，脱敏凭证、cookie、token、
  secret 与 API key，并将 `FULL` JSON body 捕获限制为通过 `jfoundry.web.mvc.logging.max-body-bytes` 或
  `jfoundry.web.rest-client.logging.max-body-bytes` 配置的上限，默认 8 KiB、最大 65536；取值超出
  1 到 65536 时启动失败。客户端时长在响应 header 到达时结束；Servlet
  时长在同步或异步终态完成时结束。两者都不是端到端客户端延迟，也不是业务审计事件。
- 对于 Spring Boot Native Image，`jfoundry.outbox.dispatcher.enabled` 在 AOT 时求值。构建时设为
  `false` 后，不能再靠启动参数打开 worker。
- `OutboxDispatcher` 是派发服务端口。`JdkOutboxWorker` 是进程内定时器，负责派发、恢复和清理。
  应用不应自己再去定时调用 `OutboxDispatcher`。
