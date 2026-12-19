# MyBatis-Plus 实现

该实现使用 MyBatis-Plus 满足[聚合持久化](../capabilities/aggregate-persistence.md)和[可靠消息](../capabilities/reliable-messaging.md)契约。

## 聚合持久化

持久化数据对象继承 `MybatisPlusAggregateData<K>` 并使用数据库友好的 ID。`MybatisPlusDataMapper` 在仓储边界转换 ID、数据和聚合。`MybatisPlusAggregateRepository` 为一个 `MybatisPlusAggregateData`、一个 `MybatisPlusDataMapper` 和一个 `BaseMapper` 提供完整默认实现。

多表聚合存在 MyBatis-Plus 根记录时，`doAdd`、`doModify` 和 `doRemove` 是 final。从属记录同步放在 `afterInsert`、`afterUpdate` 和 `afterRemove`。这三步是同一次聚合写入的后半段：根语句已经成功，聚合写入尚未结束。它们只在根语句接受了当前持久化上下文里加载或新增的那个聚合实例之后运行，并且发生在记录持久化状态之前。失败与根语句留在同一个事务里。还原需要从属记录时，`doFindById` 仍可委托给 `loadAggregate`。否则直接继承 `AbstractAggregateRepository`。业务适配器仍负责还原和从属记录同步。

若需要持久化所有的乐观锁，在根数据对象的版本字段上标注 `@Version`，配置 `OptimisticLockerInnerInterceptor`，并将数据对象类型传给 `MybatisPlusAggregateRepository`。仓储会处理已加载版本追踪、`updateById` 版本还原、零行冲突、已追踪版本推进以及 ID 加版本的删除。未标注 `@Version` 的数据对象保持不追踪行为。

普通单表条件、排序、更新和删除优先使用 Lambda Wrapper。一个原子语句或数据库特定行为不可或缺时，例如 compare-and-set 更新，保留显式 SQL。

### 直接装配 MyBatis-Plus

MyBatis-Plus 适配器是运行时无关的，但不是开箱即用的运行时引导方案。Spring Boot 之外，应用负责配置 MyBatis-Plus、开启和完成每个事务，并注册映射器。配置 `@Version` 时，还必须向 `MybatisPlusAggregateRepository` 提供事务作用域内的 `AggregatePersistenceContext`；该上下文保存加载时的版本，供后续更新和删除使用。未配置 `@Version` 的仓储不保留版本状态，但其数据库操作仍应位于应用自己的事务内。

Spring Boot 可通过 `jfoundry-persistence-mybatis-plus-spring-boot-starter` 装配该能力。Quarkus 当前没有
jfoundry MyBatis-Plus 运行时集成；不要从运行时无关适配器推导出该支持。已支持的 Spring Boot
装配见 [Spring Boot](../runtimes/spring-boot.md)，Quarkus 当前能力范围见 [Quarkus](../runtimes/quarkus.md)。

对于实现 `AuditStampHolder` 的持久化数据对象，该 Spring Boot 启动器还会注册
`MybatisPlusAuditMetaObjectHandler`。应用自行定义字段及 MyBatis-Plus 映射注解；该处理器使用
运行时的 `AuditStamping`，并在应用提供任意 `MetaObjectHandler` 时回退。

## Outbox 与 Inbox 存储

通过 `MybatisPlusConnectionAccess` 复用当前 `SqlSession` 的连接。框架表使用 JDBC，存储不会注册业务拦截器、分页插件或映射器。

内置 `OutboxMessageStore` 选择 `jfoundry-outbox-mybatis-plus-spring-boot-starter`，内置 `InboxMessageStore` 选择 `jfoundry-inbox-mybatis-plus-spring-boot-starter`。两者均为显式选择；`jfoundry-persistence-mybatis-plus-spring-boot-starter` 只装配业务持久化，不会引入任一存储。SQL 模板仍由业务应用迁移流程拥有。

这三个启动器还会引入 `mybatis-plus-spring-boot-native-image`，版本由 `jfoundry-spring-boot-dependencies` 管理，而不是由应用声明。该构件的自动配置只在 Spring AOT 处理期间生效，因此不会改变普通 JVM 启动。不要直接声明这个 Baomidou 坐标。

在 Spring Boot 下，默认 Outbox 派发器和 Inbox 模板使用 `TransactionRunner` 包裹各自的数据库阶段。即使单次 MyBatis 映射器调用可以自行提交，这仍不可省略：处理器与 Inbox 的 `PROCESSED` 状态迁移必须保持原子性。

运行时装配和用户替换行为见 [Spring Boot](../runtimes/spring-boot.md)，条件和配置项见[参考](../reference/spring-boot-autoconfiguration.md)。
