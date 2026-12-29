# 框架边界设计

本文面向维护者和贡献者，定义框架代码的归属，并说明 jfoundry 如何保持 core 不依赖具体运行时框架。

## 核心决策

jfoundry core 模块不得依赖 Spring、Spring Boot、Helidon、Quarkus、Micronaut、CDI 或 Jakarta EE 运行时集成 API。jMolecules 和 `slf4j-api` 等稳定且低侵入的库只有在表达契约时才可进入 core。

`jfoundry-core`、`jfoundry-integrations`、`jfoundry-runtime` 和 `jfoundry-testing` 都是目录分组，各自没有聚合 POM。根 POM 直接列出 `jfoundry-core` 下的领域、应用和基础设施三个聚合模块。测试工具由 `jfoundry-testing` 下的独立模块提供，使用方只在测试期依赖它。

`jfoundry-runtime` 存放外层运行时适配器。`jfoundry-jakarta` 包含由多个 Jakarta 运行时复用的可移植 JAX-RS 与 JTA 实现，但不负责 CDI 注册或容器生命周期。Spring 使用 `runtime/`、`autoconfigure/` 和 `starters/`，Quarkus 使用 `runtime/` 和 `deployment/`；每种运行时均直接包含一个 `jfoundry-<runtime>-integration-tests` 模块。

框架内部用 jMolecules 注解声明 Onion 简化风格的环：`io.huahill.jfoundry.domain..` 是领域环，`io.huahill.jfoundry.application..` 是应用环；基础设施环除 `io.huahill.jfoundry.infrastructure..` 外，还包含共享的 HTTP、入站 Web 和 Problem Details 适配器包根 `http..`、`web..`、`webmvc..` 与 `problem..`。`jfoundry-jakarta` 和 `jfoundry-runtime` 下的运行时适配器在各自的包上声明 `@InfrastructureRing`。Spring Boot 自动配置和 Quarkus deployment 模块是装配代码，不属于任何环。`FrameworkModuleRules` 守护这些边界，每个 `jfoundry-<runtime>-integration-tests` 模块会在其类路径上执行这组规则。

## 模块职责

| 区域 | 模块 |
|------|------|
| 领域 | `jfoundry-domain-core`、`jfoundry-statemachine-core`、`jfoundry-workflow-core` |
| 测试支持 | `jfoundry-test-support`、`jfoundry-jdbc-tck`（`test` 作用域） |
| 应用契约 | `jfoundry-application-core`、`jfoundry-transaction-core`、`jfoundry-domain-event-core`、`jfoundry-messaging-core`、`jfoundry-outbox-core`、`jfoundry-domain-event-outbox-core`、`jfoundry-inbox-core`、`jfoundry-workflow-engine` |
| 核心基础设施 | `jfoundry-persistence-core`、`jfoundry-domain-event-persistence-bridge`、`jfoundry-web`、`jfoundry-jdbc`、`jfoundry-workflow-jdbc`、`jfoundry-inbox-jdbc`、`jfoundry-outbox-jdbc` |
| 可选技术适配 | `jfoundry-persistence-jpa`、`jfoundry-persistence-mybatis-plus`、`jfoundry-lock-redisson`、`jfoundry-messaging-jackson`、`jfoundry-observability-otel` |
| 共享 Jakarta 适配器 | `jfoundry-http-jaxrs`、`jfoundry-web-jaxrs`、`jfoundry-restclient-jaxrs`、`jfoundry-transaction-jta`、`jfoundry-domain-event-jta`、`jfoundry-lock-el` |
| Spring 运行时集成 | `jfoundry-runtime/jfoundry-spring/runtime/*` |
| Spring Boot 集成 | `jfoundry-runtime/jfoundry-spring/autoconfigure/*`、`jfoundry-runtime/jfoundry-spring/starters/*` |
| Spring 集成测试 | `jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests` |
| Quarkus 运行时集成 | `jfoundry-runtime/jfoundry-quarkus/runtime/*`、`deployment/*` |
| Quarkus 集成测试 | `jfoundry-runtime/jfoundry-quarkus/jfoundry-quarkus-integration-tests` |
| Helidon MP 运行时集成 | `jfoundry-runtime/jfoundry-helidon` 下直接按能力划分的 `jfoundry-*-helidon` 模块 |
| Helidon 集成测试 | `jfoundry-runtime/jfoundry-helidon/jfoundry-helidon-integration-tests` |

## 运行时能力命名

入站 HTTP 服务端适配器使用 `web`，出站 HTTP 客户端适配器使用 `restclient`。Quarkus extension 保留
`-runtime` 与 `-deployment` 后缀，因为两者构成真实的 Quarkus extension 配对。Helidon 没有对应的
deployment 构件，因此能力构件使用不带 `-runtime` 的 `jfoundry-<capability>-helidon`。

Spring 将共用的 HTTP 日志策略适配放在 `jfoundry-http-spring`，将入站 Spring MVC 行为放在
`jfoundry-webmvc-spring`，将出站 `RestClient` 行为放在 `jfoundry-restclient-spring`。对应的
Spring Boot 自动配置模块与启动器仍按能力划分。

两个 Jakarta 运行时都按能力划分事务、本地领域事件与聚合持久化上下文集成。Quarkus 使用相互匹配的
`jfoundry-transaction-quarkus-*`、`jfoundry-domain-event-quarkus-*` 与
`jfoundry-persistence-quarkus-*` runtime/deployment 配对；Helidon 使用没有 deployment 构件的
`jfoundry-transaction-helidon`、`jfoundry-domain-event-helidon` 与 `jfoundry-persistence-helidon`。

领域事件、持久化和 Outbox 是相互独立的能力。`jfoundry-domain-event-core` 负责进程内事实及其派发生命周期；
`jfoundry-persistence-core` 只暴露与事件无关的 `AggregatePersistenceObserver` 持久化成功观察钩子；
`jfoundry-outbox-core` 负责通用消息状态机、存储契约、派发、重试、恢复和清理。可选的
`jfoundry-domain-event-persistence-bridge` 将持久化成功适配到 `DomainEventContext`，因此应用仍可自动收集事件，
而通用持久化不必依赖领域事件。可选的 `jfoundry-domain-event-outbox-core` 将选定领域事件映射为稳定集成消息，
再通过通用 Outbox 契约追加。

## 放置规则

- Spring Framework 生命周期、事务同步、调度、事件发布、MVC API 和 Spring 侧客户端包装器位于 `../../../../jfoundry-runtime/jfoundry-spring/runtime`。
- Spring Boot 条件、`@ConfigurationProperties`、Bean 装配、元数据和 `AutoConfiguration.imports` 位于 `../../../../jfoundry-runtime/jfoundry-spring/autoconfigure` 下对应的能力模块。
- Spring 中间件和 Testcontainers 验证位于 `jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests`。
- 多个运行时共用的可移植 JAX-RS 过滤与正文日志、Jakarta Transactions 执行和 JTA 领域事件协调位于
  `jfoundry-runtime/jfoundry-jakarta`。这些模块不注册 CDI Bean 或 provider；具体运行时仍负责发现、生命周期、
  配置项、日志桥、构建期处理与原生镜像集成。
- Quarkus 运行时和原生镜像验证位于 `jfoundry-runtime/jfoundry-quarkus/jfoundry-quarkus-integration-tests`；未来的 Quarkus 中间件或 Testcontainers 验证也位于该模块。
- Helidon CDI 生命周期、JTA、JAX-RS、调度和 JPA 集成位于 `jfoundry-runtime/jfoundry-helidon` 下直接按能力划分的模块；当前原生镜像验证位于 `jfoundry-runtime/jfoundry-helidon/jfoundry-helidon-integration-tests`，未来的 Helidon 中间件或 Testcontainers 验证也位于该模块。Helidon 没有中间 `runtime` 目录、JFoundry 部署模块或启动器层。
- 使用方应直接依赖领域、应用和框架无关适配器模块。运行时专属启动器只是依赖入口，
  不得承载运行时行为。
- 核心基础设施位于 `jfoundry-core/jfoundry-infrastructure`。可选技术适配器位于 `jfoundry-integrations`。该目录与 `jfoundry-runtime` 一样只做分组，子模块直接继承根 POM。
- 消息代理客户端 `MessageSender` 适配器位于各自的运行时集成；应用层 `MessageSender` 与 `SendResult` 契约仍保持运行时无关。
- 运行时特定的中间件集成测试和 Testcontainers 兼容性验证位于相应运行时直接包含的集成测试模块；运行时无关测试紧邻其所验证的 core 或 infrastructure 实现。

## 依赖管理边界

`jfoundry-foundation-dependencies` 只管理运行时无关、且选定运行时平台 BOM 尚未管理的库和测试工具。同一组件族的运行时无关坐标可以由 Foundation 管理，但其运行时特定的启动器、部署制品或原生镜像集成不得进入 Foundation。例如，Foundation 管理 MyBatis-Plus、Redisson 和 jMolecules 的运行时无关坐标，但不管理它们的 Spring 特定制品。

Foundation 不得再声明 Spring Boot、Quarkus 或 Helidon 平台 BOM 已经管理的栈，包括 JUnit、Mockito、Jackson、SLF4J、OpenTelemetry、Kafka/RabbitMQ/RocketMQ 客户端、Hibernate 和 JDBC 驱动。这些版本跟随选定运行时。根 `jfoundry-parent` 可以导入 JUnit、Jackson、OpenTelemetry、SLF4J、Mockito 和 AssertJ BOM 以便编译 JFoundry 自身。它不得直接钉死这些 GA，否则会覆盖更近的运行时 BOM。这些 BOM 的版本属性使用运行时平台尚未占用的名称。

公共 `jfoundry-dependencies` BOM 管理 DDD、测试支持和框架无关模块。各运行时 BOM 管理对应的运行时模块：`jfoundry-spring-boot-dependencies` 管理 Spring Boot 集成坐标，`jfoundry-quarkus-dependencies` 管理 Quarkus 坐标，`jfoundry-helidon-dependencies` 管理 Helidon 坐标。Quarkus 和 Helidon 共同导入 `jfoundry-jakarta-dependencies` 以管理可移植 Jakarta 适配器。运行时 BOM 与聚合 BOM、Foundation BOM 保持独立。若官方平台 BOM 会破坏 Foundation 所管理的运行时无关组件，运行时 BOM 可以提供范围严格且已记录原因的兼容性覆盖；Helidon 与 Quarkus 的 Jackson annotations 覆盖，以及 Helidon 对 Testcontainers 核心坐标的覆盖，即属于此类例外。

测试依赖遵循同一边界。core 模块可以使用运行时无关的 JUnit、AssertJ、Mockito、H2 或持久化框架原生测试支持。凡是启动 Spring、Quarkus 或 Helidon 的测试，都必须位于对应的直接运行时集成测试模块，并在该模块中声明相应运行时测试栈。

Jakarta 规范本身不等同于应用运行时。当某个可移植规范 API 能表达基础设施适配器的技术契约时，运行时无关的
基础设施适配器可以按最小范围依赖该 API；例如，`jfoundry-web` 通过可选的 Jakarta Validation API 转换
`ConstraintViolation`。这一规则不适用于领域层和应用层。由多个运行时复用、面向容器的可移植实现位于
`jfoundry-jakarta`，而不是 core；CDI 生命周期、运行时注册、provider 与运行时异常分类仍位于具体运行时适配器中。

CI 在 Maven 测试前运行 `scripts/verify-dependency-boundaries.sh`。该 XML 感知检查器扫描全部 reactor POM，包括测试依赖与依赖管理，并拒绝跨运行时坐标、core 中的运行时依赖以及 Foundation 中的运行时特定坐标。夹具测试和工作流自检会确保该门禁被删除或弱化时 CI 立即失败。

## Java 空值契约

领域层、应用层，以及选定的基础设施公共契约使用 JSpecify `@NullMarked`，默认把引用类型声明为非空。
选定的基础设施面是持久化查找和请求关联。运行时装配、自动配置、部署处理器和集成测试包默认不标记，
除非它们暴露公共的可空契约。

公共 API 中确实支持 `null` 的位置使用 `@Nullable`，例如 `AggregateRepository.findById` 查询不到聚合、
可选的消息路由键、可选的请求关联输入，以及 Outbox/Inbox 的可选状态。已经返回 `Optional` 的查找保持
该形状，而不是改回 `null`。可变的 `InboxMessage`、`OutboxMessage` 以及 JPA/MyBatis 映射类型在类边界
保留 `@NullUnmarked`：它们通过无参构造和映射器分阶段填充，在这一过程中对象会暂时处于不完整状态；
其中稳定的可空属性仍显式标注。

这些注解只为 Java 静态分析提供元数据，不执行运行时校验，也不替代构造器检查、
`Objects.requireNonNull`、领域不变式或 HTTP/容器边界的 Jakarta Validation。新增领域层、应用层、
持久化和请求关联包应使用 `@NullMarked`；只有当 `null` 确实属于受支持契约时才使用 `@Nullable`；
`@NullUnmarked` 仅限于暂时无法表达可靠静态契约的特定生命周期迁移边界。

## 可靠消息边界

`jfoundry-outbox-core` 拥有通用消息模型、存储契约、派发服务、重试/退避契约和状态机，不依赖领域事件。

`jfoundry-domain-event-outbox-core` 只拥有可选的领域事件到 Outbox 映射：外部化规则、路由、载荷映射和
`DomainEventOutboxRecorder`。它不替代通用 Outbox 状态机，也不是进程内领域事件分发的必要模块。

`jfoundry-domain-event-persistence-bridge` 是聚合持久化成功与领域事件收集之间的可选适配器，不是持久化核心，
通用持久化不依赖它。

`jfoundry-outbox-spring-boot-autoconfigure` 拥有 Outbox 配置项、条件和 Bean 装配，包括启动 `JdkOutboxWorker`。
`OutboxDispatcherProperties` 及关联属性位于这里，因为属性绑定属于 Boot 职责。可选的领域事件到 Outbox 派发器位于
`jfoundry-domain-event-outbox-spring`；只有应用同时需要两项能力时才显式组合。

框架表通过 JDBC 访问。Workflow、Inbox、Outbox 分别使用 `jfoundry-workflow-jdbc`、`jfoundry-inbox-jdbc`、`jfoundry-outbox-jdbc`。运行时通过 `JdbcConnectionAccess` 提供业务事务使用的连接。应用负责迁移建表，框架不会自动建表。生产数据库支持 MySQL 和 PostgreSQL，H2 用于本地测试。框架根据每次借用的连接选择 [JDBC 方言](../persistence/jdbc-dialects.md)。无匹配或匹配冲突时，存储在执行 SQL 前报错。Inbox 还需要匹配的原子插入策略。

实现机制和数据库限制属于 [JPA 实现指南](../persistence/jpa.md)。能力状态模型和 SQL 模板策略属于[可靠消息](../capabilities/reliable-messaging.md)。

## 合并验证

所有变更必须通过 Pull Request 进入 `main`，并使用 GitHub 的 `Squash and merge` 策略；不允许直接推送。压缩提交的标题使用 Pull Request 标题。始终执行的 `Merge gate` 是必需状态检查。仅文档变更（`README.md`、`README_ZH.md`、`AGENTS.md`、`docs/**` 和 `skills/**`）运行文档检查，并跳过仓库元数据、Dependency Review 以及完整的 Java、运行时和原生镜像矩阵。同一拉取请求只要还改了这些路径以外的文件，就按代码变更处理。代码变更则要求仓库元数据、Pull Request 中的 Dependency Review、单元测试、打包、Maven 4 兼容性，以及与改动范围对应的全部运行时中间件和原生镜像验证任务成功（推送到 `main` 和手动触发始终运行完整运行时矩阵）。必需任务被跳过、取消或失败都不能满足门禁要求。

贡献者应在推送分支前运行与所改能力对应的本地 CI 对齐阶段。本地验证可以缩短反馈时间，但不能替代服务端门禁。

## 验收标准

- 领域层和应用层模块对 Spring、Spring Boot、Helidon、Quarkus、Micronaut、CDI、Jakarta API、消息代理客户端
  和持久化框架细节没有编译期或仅提供依赖。基础设施适配器可以使用范围严格的可移植 Jakarta 规范 API，但不得
  依赖容器集成 API。
- 适配器模块不得直接注册 Spring Boot 自动配置。
- 启动器保持为轻量依赖选择。
- 未来运行时集成可以复用核心 SPI 和运行时无关适配器，而不依赖 Spring Boot。
- 基于 Jakarta 的运行时复用 `jfoundry-jakarta` 实现，同时在各自模块内保留运行时注册、生命周期、配置、日志、
  构建期与原生镜像行为。
- Foundation 只管理运行时无关坐标；各运行时 BOM 管理与自身匹配的生态。
- core 测试不得通过宽泛的启动器依赖间接获得运行时测试框架。
- 领域层、应用层、持久化和请求关联包使用 JSpecify 声明 Java 空值默认规则，并显式标注受支持的可空 API 位置。
