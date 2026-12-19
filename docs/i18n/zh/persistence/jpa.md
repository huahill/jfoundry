# JPA 实现

该实现使用 Jakarta Persistence 满足[聚合持久化](../capabilities/aggregate-persistence.md)和[可靠消息](../capabilities/reliable-messaging.md)契约。

## 聚合持久化

受支持的默认形态是每个聚合一个由 JPA 管理的实体图。`JpaAggregateRepository` 通过 `JpaEntityAccess` 加载实体图，追踪受管理的根实体，把聚合变更应用到同一个图，并在报告成功前 flush。它从不调用 `merge`；加载、领域行为和 `modify(...)` 必须位于同一个事务和持久化上下文。

`JpaAggregateMapper` 创建和还原实体图、转换 ID，并把当前聚合状态同步到受管理的实体图。它不提供跨多个表或实体图的通用手工同步。

乐观并发控制时，在实体图根实体上标注 `@Version`，并确保每次实体图变更都会改变根实体的持久化属性。子实体变更不会仅因根实体存在 `@Version` 就参与并发控制；映射器可在同步子实体变更时显式触及根实体。并发根更新会在仓储刷新时以 `ConflictException` 报告。

JPA 业务运行时装配使用 `jfoundry-persistence-jpa-spring-boot-starter`。它不会引入 Outbox 或 Inbox 存储。

Quarkus 环境中，加入 `jfoundry-transaction-quarkus-runtime`、`jfoundry-persistence-quarkus-runtime`、
`jfoundry-persistence-jpa`、
`jfoundry-persistence-jpa-quarkus-runtime`、Quarkus Hibernate ORM 和所选数据源扩展即可。由 CDI 管理的
`JpaAggregateRepository` 会从 jfoundry Quarkus 扩展获得事务作用域内的
`AggregatePersistenceContext`。应使用 `TransactionRunner` 作为事务边界，业务代码无需创建或设置该上下文。
JPA Quarkus capability 会翻译已知 Hibernate 可用性失败，应用可以使用自己的 CDI
`PersistenceFailureTranslator` 覆盖它。
运行时装配要求见 [Quarkus](../runtimes/quarkus.md)。

Helidon MP 环境中，加入 `jfoundry-persistence-jpa-helidon`，再配置应用自己的 Helidon CDI
JPA/Hibernate 集成、数据源和持久化单元。该构件会引入 `jfoundry-persistence-jpa` 与
`jfoundry-persistence-helidon`；后者提供事务绑定的持久化上下文，Helidon JPA 构件则补充已识别的
Hibernate 可用性失败转换。
显式依赖组合和原生镜像限制见 [Helidon MP](../runtimes/helidon.md)。

### 直接装配 JPA 或 Hibernate

JPA 适配器是运行时无关的，但不是开箱即用的原生 Hibernate 引导方案。Spring Boot、受支持的 Quarkus 和 Helidon
装配之外，应用负责创建 `EntityManagerFactory`、开启和完成每个事务、向持久化单元注册聚合实体，并向
`JpaAggregateRepository` 提供事务作用域内的 `AggregatePersistenceContext`。仓储只能在该持久化上下文和事务内使用。

JPA 适配器通过 `JpaEntityAccess` 接口读取和查询，而不是直接调用 `EntityManager`。Jakarta Persistence 4.0 把 `find`、`createQuery` 和 `createNativeQuery` 从 `EntityManager` 移到了新的父接口 `EntityHandler`。`jfoundry-persistence-jpa` 基于 Persistence 3.x 编译，随附的 `EntityManagerJpaEntityAccess` 在字节码中指向 `EntityManager`。JVM 在 4.0 上会通过父接口解析这些调用，但原生镜像分析不会。在 Persistence 4.0 上装配时，必须把基于 4.0 编译的 `JpaEntityAccess` 传给 `JpaAggregateRepository` 中接收它的构造器。不接收 `JpaEntityAccess` 的构造器使用 `EntityManagerJpaEntityAccess`。`persist` 等写操作仍在传入的 `EntityManager` 上执行。

## Outbox 与 Inbox 存储

Spring Boot 显式选用 `jfoundry-outbox-jpa-spring-boot-starter` 或 `jfoundry-inbox-jpa-spring-boot-starter`。
[Quarkus](../runtimes/quarkus.md) 使用 `jfoundry-outbox-jpa-quarkus-runtime` 或 `jfoundry-inbox-jpa-quarkus-runtime`。
[Helidon MP](../runtimes/helidon.md) 使用 `jfoundry-outbox-jpa-helidon` 或 `jfoundry-inbox-jpa-helidon`。
`JpaConnectionAccess` 通过 `EntityManager.callWithConnection` 复用业务事务连接。框架表无需注册为 JPA 实体，存储不会清空业务持久化上下文。
表结构、数据库支持和事务边界见[可靠消息](../capabilities/reliable-messaging.md)。
