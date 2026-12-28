# 可靠消息：Outbox 与 Inbox

Transactional Outbox 在同一数据库事务中记录一条待发的集成消息，稍后再派发到消息代理。领域事件是独立的进程内事实模型，并不依赖 Outbox。建模约定见[领域事件](../modeling/domain-event.md)。只有已收集的领域事件必须可靠到达其他进程时，才把两者组合起来。进程内事件处理不需要 Outbox。不是从领域事件派生的集成消息应使用 `OutboxTemplate`。Inbox 为一条消息与一个消费者的组合提供消费端幂等。

直接发布消息代理以及选择传输适配器见[消息传输](message-delivery.md)。可靠消息将所选传输与 Outbox 记录和可选 Inbox 幂等组合，但它自身不选择消息代理。

![transactional-outbox.png](../../assets/outbox/transactional-outbox.png)

## 组合能力

Outbox 由相互独立的选择组合而成。模块名中的 ORM 或调度器后缀表示该能力的一种适配器，不表示一套完整的 Outbox 方案。

| 决策 | 作用 | Spring Boot 选择 |
|---|---|---|
| Outbox 能力 | 负责记录通用集成消息、恢复、清理和协调派发 | `jfoundry-outbox-spring-boot-starter` |
| 领域事件 Outbox 组合 | 将选定领域事件映射为通用 Outbox 消息 | `jfoundry-domain-event-outbox-spring-boot-starter` |
| 存储适配器 | 持久化 `OutboxMessageStore` 记录 | `jfoundry-outbox-jpa-spring-boot-starter`、`jfoundry-outbox-mybatis-plus-spring-boot-starter` 或应用实现 |
| 派发 worker | 周期性领取并发送已记录消息 | 由 Outbox 能力通过 `JdkOutboxWorker` 内置提供 |
| 消息传输 | 发送已领取的消息载荷 | 消息代理专用的 `jfoundry-messaging-*-spring-boot-starter` 或应用 `MessageSender` |

聚合持久化是另一项独立选择。`jfoundry-persistence-*-spring-boot-starter` 持久化业务聚合，
`jfoundry-outbox-*-spring-boot-starter` 持久化 Outbox 记录；选择其中一项不会自动选择另一项。

职责独立不表示每项都要声明一个直接 Maven 依赖。内置存储启动器会传递引入
`jfoundry-outbox-spring-boot-starter`，应用无需重复声明。这只是 Spring Boot 装配便利；存储仍可替换。
`OutboxDispatcher` 是派发服务端口，`JdkOutboxWorker` 是 Spring、Quarkus 和 Helidon 上的进程内定时器。
仅记录进程才需要设置 `jfoundry.outbox.dispatcher.enabled=false`。

领域事件 Outbox 组合刻意独立于这两项能力。Spring 组合启动器包含领域事件、通用 Outbox、持久化桥接层和
领域事件 Outbox 自动配置。Quarkus 与 Helidon 提供对应的显式模块：`jfoundry-domain-event-outbox-quarkus-runtime`
和 `jfoundry-domain-event-outbox-helidon`；它们的通用 Outbox 模块不会注册领域事件 Bean。因此，仅使用领域事件的应用
不会得到 Outbox 记录器，仅使用通用 Outbox 的应用也不会得到领域事件上下文或派发器。

应用不应自己调度 `OutboxDispatcher`。运行时适配器会在 Outbox 派发开启时启动 `JdkOutboxWorker`。

## 事件流

下面这条链路是可选组合：已收集的领域事件变成 Outbox 行。Outbox 本身不要求领域事件；`OutboxTemplate` 把显式集成消息写到同一套存储和派发路径上。

```text
聚合显式记录领域事件
  -> 自动运行时会在最外层应用服务成功完成后提取事件
     （或者由手工派发器提取）
  -> 外部化选择主题、键和消息载荷
  -> 与业务变更在同一数据库事务写入 Outbox 行
  -> 派发器领取后经由 MessageSender 发送
  -> 消费端使用 InboxTemplate 实现幂等
```

自动收集不会从持久化变更或对象状态推断领域事实。聚合的业务行为使用 `recordEvent(...)` 显式记录事实；在自动运行时中，应用业务代码通常不调用 `drainEvents()`。该方法仍是运行时集成和刻意采用手工派发时使用的运行时无关交接 SPI。

自动外部化提供两条路径。领域事件本身就是刻意维护的稳定公共契约时，可使用 `@Externalized` 直接序列化该事件。`@Externalized` 和 `@MessageRouting` 只声明静态主题，不会读取事件属性；因此注解路径写入的 Outbox 行没有消息 key，也没有聚合元数据。需要版本化集成契约，或者需要 key、聚合类型、id 和版本时，应用提供 `DomainEventExternalizer<E>` Bean：它将已被自动收集的领域事件映射为零到多个 `ExternalizedEvent`，框架在当前事务中完成序列化和追加。每个映射结果提供稳定的 `payloadType`、载荷、主题、键和可选聚合元数据。源领域事件提供来源事件 ID 与 `occurredAt`；每条映射后的 Outbox 行拥有自己的 `event_id`。对于 `@Externalized` 事件，存储与线上的 `payloadType` 是目标主题。

匹配到外部化器时，其优先级高于 `@Externalized`，即使它有意返回空消息列表也是如此，因此同一个领域事件不会经由两条路径写入两次。没有匹配外部化器时，现有的显式注解路径保持不变。映射失败或映射元数据非法会使业务事务失败。对于并非来自已收集领域事件的集成消息，仍可使用 `OutboxTemplate`；它加入调用方事务，不会自行开启事务或同步发送。

## Payload 契约

将 `payloadType` 视为稳定的契约名称，而不是 Java 类名。派发会把该契约名复制到信封头 `jfoundry.payload-type`；消费者应按该信封契约反序列化，而不是按 Java 类名。应选择保持消息格式可移植且不暴露 JVM 类型名的消息载荷序列化器。

## Outbox 状态机

- `PENDING`：已写入，等待派发。
- `DISPATCHING`：已被派发器领取。
- `PUBLISHED`：发送成功。
- `FAILED`：本次发送失败，等待重试。
- `DEAD_LETTERED`：超过最大重试次数。

Recovery 将卡住的 `DISPATCHING` 消息恢复为 `PENDING`。Cleanup 只删除过期终态记录。运行时特定的派发触发器和维护任务调度属于实现关注点。

## 运行时事务边界

`OutboxTemplate.append(...)` 加入业务事务，不会自行开启独立事务。业务数据与 Outbox 存储通常选择相同的持久化技术，并确保两次写入加入同一个本地事务。

Spring Boot 运行时的派发使用三个独立的短数据库事务：领取记录、在数据库事务外发送每条已领取的消息载荷、再记录发送结果。恢复和每个清理批次也在独立事务中执行。JPA 和 MyBatis-Plus 适配器共用遵循上述语义的 JDBC 存储。

`InboxTemplate` 先在新事务中领取消息。处理器与 `PROCESSED` 状态迁移在第二个独立事务中执行。处理器失败时，该事务回滚，新的事务会记录 `FAILED`，然后重新抛出原始异常。只有存在 `TransactionRunner` 时，Boot 才会创建具备该语义的模板。直接使用 `new InboxTemplate(store)` 属于手工运行时 API，调用方必须为存储提供所需的事务边界。

## Inbox 所有权与恢复

Inbox 在消息处于 `PROCESSING` 时持久化租约（`claimed_at`）和不透明的领取令牌（`claim_token`）。处理器所有者必须携带该令牌，才能记录 `PROCESSED` 或 `FAILED`，从而防止租约过期的处理器覆盖新所有者的结果。重投递会立即领取 `FAILED` 记录；仍在租约内的 `PROCESSING` 记录会被跳过，租约过期后才能以新令牌重新领取。处理器失败会记录为 `FAILED`，再重新抛出原始异常，因此消息代理仍可控制其重试、否定确认和死信策略。应用迁移必须为表增加 `claimed_at`、`claim_token` 以及 `(status, claimed_at)` 查询索引。

## SQL 模板与启动期校验

全量建表模板位于 `jfoundry/sql/`（`jfoundry-outbox-core` 拥有 Outbox 路径，`jfoundry-inbox-core` 拥有通用 Inbox 路径）。
在默认 `MANUAL` 模式下，JFoundry 仅执行无 DDL 权限的启动期只读表结构校验，从不自动建表。请将模板复制到业务应用的迁移流程中，
或按[框架表结构管理](../persistence/schema-management.md)显式引入 `jfoundry-schema-migrator-jdbc`。两项存储均通过
`jfoundry.outbox.table-prefix` 与 `jfoundry.inbox.table-prefix`（默认 `jfoundry_`）派生表名：

```text
jfoundry/sql/outbox/mysql/create_outbox_event.sql
jfoundry/sql/outbox/postgresql/create_outbox_event.sql
jfoundry/sql/inbox/common/create_inbox_message.sql
```

## 实现指南

| 需求 | 指南 |
|------|------|
| MyBatis-Plus Outbox 和 Inbox 存储 | [MyBatis-Plus](../persistence/mybatis-plus.md) |
| 通过 JPA 连接使用 Outbox 和 Inbox 存储 | [JPA](../persistence/jpa.md) |
| Quarkus Outbox 运行时与 Kafka 投递，以及可选的领域事件 Outbox 组合 | [Quarkus](../runtimes/quarkus.md) |
| Helidon MP Outbox 运行时与 Kafka 或 RabbitMQ 投递，以及可选的领域事件 Outbox 组合 | [Helidon MP](../runtimes/helidon.md) |
| Spring Boot 能力装配和派发器配置 | [Spring Boot](../runtimes/spring-boot.md) |

启动器、配置项和注册条件查询请使用 [Spring Boot 自动配置](../reference/spring-boot-autoconfiguration.md)。

## 投递所有权

实现 `OutboxMessageStore` 时，成功和失败回写都要携带当前领取令牌。已移除无令牌重载。
缺失、空白或已被替换的令牌不能结算记录。重新激活会同时核对死信状态和读取时的更新时间，
匹配后才清除错误、重置重试预算。迟到的请求不能覆盖新执行者的领取。

在事务中调用 `deliveries(eventIds)` 批量读取投递证据，核对事件标识、主题和载荷键。
结果缺项表示查不到记录，查询抛错表示本次读取失败，两者均不能作为投递失败的依据。
业务系统负责决定如何处理 `DEAD_LETTERED`，消费端仍需保证幂等。另见[工作流](workflow.md)。

## 框架表与数据库支持

框架表通过 JDBC 访问。Workflow、Inbox、Outbox 分别使用 `jfoundry-workflow-jdbc`、`jfoundry-inbox-jdbc`、`jfoundry-outbox-jdbc`。运行时通过 `JdbcConnectionAccess` 提供业务事务使用的连接。应用负责迁移建表，框架不会自动建表。生产数据库支持 MySQL 和 PostgreSQL，H2 用于本地测试。框架根据每次借用的连接选择 [JDBC 方言](../persistence/jdbc-dialects.md)。无匹配或匹配冲突时，存储在执行 SQL 前报错。Inbox 还需要匹配的原子插入策略。

从旧版升级时保留运行时启动器和表结构。直接使用旧存储构件的应用应切换到对应的 JDBC 构件，移除框架实体扫描、Mapper 注册和自定义 JPA 领取策略。自定义存储通过应用层存储接口提供。业务分页需要自行引入分页插件。
