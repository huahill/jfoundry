# 升级指南

在[变更日志](../../../../CHANGELOG.md)中查看当前版本与目标版本之间的变化。较早版本的记录见 [GitHub Releases](https://github.com/huahill/jfoundry/releases)。
框架和运行时的依赖管理统一使用 `${jfoundry.version}`，升级后重新构建所有模块。按项目实际使用的能力选择迁移步骤。

## 领域与测试依赖

- 将原来的 `jfoundry-domain` 依赖替换为 `jfoundry-domain-core`。原坐标现为聚合 POM。
- 直接使用状态机时引入 `jfoundry-statemachine-core`。只有接入[工作流](../capabilities/workflow.md)的应用才需要创建工作流表。
- 将测试依赖 `jfoundry-architecture-test` 替换为 `jfoundry-test-support`，保留 `test` 作用域和原有导入语句。

## 架构注解

将 16 个 JFoundry 架构注解别名替换为 jMolecules 原生注解。

1. 将 Java 导入及完整注解名中的 `io.huahill.jfoundry.architecture.` 替换为
   `org.jmolecules.architecture.`。后续包名、简单类名、注解目标、保留策略和 CQRS 属性不变。
2. 将已删除的依赖替换为对应的原生制品：

| 已删除制品 | 替代制品 |
|---|---|
| `io.github.huahill:jfoundry-hexagonal` | `org.jmolecules:jmolecules-hexagonal-architecture` |
| `io.github.huahill:jfoundry-onion` | `org.jmolecules:jmolecules-onion-architecture` |
| `io.github.huahill:jfoundry-cqrs` | `org.jmolecules:jmolecules-cqrs-architecture` |

替代制品的版本由 JFoundry 的 BOM 依赖链管理。核心模块已传递引入 Onion 原生注解，已具备该依赖时
无需重复声明。Hexagonal 和 CQRS 仍由项目显式选择。`@Hexagon`、`@Onion`、`@Module` 等
架构单元注解继续使用 jMolecules 原生注解。

公开规则 `FrameworkModuleRules.framework_should_use_jmolecules_architecture_annotations_internally`
也被删除，因为已不存在需要限制的包装注解。请移除对该字段的显式引用。现有规则入口继续识别原生注解。

当前用法参见[架构风格指南](../framework/architecture-styles.md)和[架构规则](../framework/archunit-rules.md)。

## Inbox、Outbox 与 JDBC

保留运行时启动器和现有表结构。直接依赖存储构件的项目，将 `jfoundry-inbox-jpa` 或
`jfoundry-inbox-mybatis-plus` 替换为 `jfoundry-inbox-jdbc`，将 `jfoundry-outbox-jpa` 或
`jfoundry-outbox-mybatis-plus` 替换为 `jfoundry-outbox-jdbc`。移除框架实体扫描、映射器注册和自定义 JPA 领取策略。
业务查询需要分页时，显式注册分页插件。

- 自定义 `OutboxMessageStore` 需实现 `deliveries(eventIds)`。标记投递成功或失败时，必须原子校验当前领取令牌和
  `DISPATCHING` 状态。原先调用无令牌方法的代码需改为传入令牌。在目标数据库上验证旧令牌、重试和事务回滚。
- 直接使用 `JdbcDialect` 的项目需要重新编译，按照 [JDBC 方言指南](../persistence/jdbc-dialects.md)替换枚举分支和
  SQL 后缀拼接。为 Inbox 扩展方言时还需提供 `InboxInsertStrategy`。详见[可靠消息](../capabilities/reliable-messaging.md)。

## Quarkus JPA 仓储

Quarkus 使用的 Jakarta Persistence 4.0 把 `find`、`createQuery` 和
`createNativeQuery` 声明在 `EntityHandler` 上，而不是 `EntityManager`。Quarkus 的 `JpaAggregateRepository`
子类必须接收 CDI `JpaEntityAccess` Bean，并把它传给接收 `JpaEntityAccess` 的构造器：

```java
@Singleton
public final class OrderRepository
        extends JpaAggregateRepository<Order, OrderId, OrderEntity, String> {

    public OrderRepository(EntityManager entityManager, JpaEntityAccess entityAccess) {
        super(entityManager, entityAccess, OrderEntity.class, new OrderMapper());
    }
}
```

使用只接收 `EntityManager` 的构造器构建的仓储仍可在 JVM 上运行，但原生镜像分析无法解析这些调用，
原生构建会失败。Spring Boot 和 Helidon 的仓储装配不变。

## 统一表前缀与启动期表结构校验

四项 JDBC 存储能力（`workflow`、`outbox`、`inbox` 与 `idempotency`）现已统一通过 `table-prefix`
（默认 `jfoundry_`）派生表名，并在启动期默认执行只读表结构校验：

1. **替换已移除的 `table-name` 配置**：
   - 将 `jfoundry.outbox.table-name` 替换为 `jfoundry.outbox.table-prefix`（物理表 `<prefix>outbox_event`）。
   - 将 `jfoundry.idempotency.table-name` 替换为 `jfoundry.idempotency.table-prefix`（物理表 `<prefix>idempotency_record`）。
   - 若历史环境使用了不符合 `<prefix><suffix>` 规则的自定义表名，请在升级前通过应用迁移调整表名或对齐前缀。
2. **更新直接构造 JDBC 存储的代码**：
   - `JdbcOutboxMessageStore` 与 `JdbcIdempotencyStore` 构造器参数已改为 `tablePrefix`（例如
     `new JdbcOutboxMessageStore(access, "app_")`）。
3. **确保启动前完成必要建表与增量索引**：
   - 在默认 `MANUAL` 模式下，只要启用了对应存储且缺少 `REQUIRED` 表、列、主键或唯一约束，启动会直接失败；
     只读检查不需要 DDL 权限。
   - 从 2.0.0 升级且尚缺 `jfoundry_workflow_task` 三个 `V002` 任务索引的数据库默认输出持续 `WARN` 并允许启动
     （设置 `jfoundry.schema.validation.fail-on-recommended=true` 时阻断）。可通过应用迁移执行
     `jfoundry/sql/workflow/{mysql,postgresql}/migrations/V002__add_workflow_task_indexes.sql`，
     或按[框架表结构管理](../persistence/schema-management.md)显式启用 `jfoundry-schema-migrator-jdbc`。
