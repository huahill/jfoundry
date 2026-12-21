# ArchUnit 规则清单

## 快速启用（推荐）

```java
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import io.huahill.jfoundry.test.archunit.HexagonalAdapterPackageConvention;
import io.huahill.jfoundry.test.archunit.JFoundryRules;

@AnalyzeClasses(packages = "com.mysoft.ci")
class CiArchitectureTest {

    @ArchTest
    ArchTests jfoundryRules = JFoundryRules.hexagonalStrict();

    @ArchTest
    ArchRule adapterPackages = JFoundryRules.hexagonalAdapterPackageConvention(
            HexagonalAdapterPackageConvention.IN_OUT);

    @ArchTest
    ArchTests jmoleculesDddRules = JFoundryRules.jmoleculesDdd();
}
```

`JFoundryRules.hexagonalStrict()` 启用 JFoundry 基础守护规则 + jMolecules Hexagonal 主架构规则 + JFoundry Hexagonal 推荐落地约定。
`JFoundryRules.jmoleculesDdd()` 引入 jMolecules 官方 DDD 规则。

所有规则组入口都返回 ArchUnit 原生 `ArchTests`，JUnit 5 引擎会逐条发现嵌套规则，不会再把 `ArchRule[]` 数组误当成单条规则。

## jfoundry 自有规则

### PersistenceRules

| 规则 | 作用 |
|------|------|
| `persistence_repository_must_not_use_transactional` | 持久化实现包下零 `@Transactional` |
| `autoconfig_must_not_use_component` | autoconfig 模块禁止 `@Component`（用 `@AutoConfiguration` + `@Bean`） |

### ValueObjectRules

| 规则 | 作用 |
|------|------|
| `value_objects_must_be_final` | ValueObject 实现类必须为 final 或 record |
| `value_object_fields_must_be_final` | ValueObject 字段必须全部为 final |
| `value_objects_must_implement_equals_and_hashCode` | ValueObject 必须实现 equals/hashCode |

### ArchitectureStyleRules

| 规则 | 作用 |
|------|------|
| `hexagonal_must_be_declared` | Hexagonal 主架构入口要求分析范围内至少存在一个 Hexagonal 角色注解 |
| `onion_simple_must_be_declared` | Onion Simple 主架构入口要求分析范围内至少存在一个简化环注解 |
| `onion_classical_must_be_declared` | Onion Classical 主架构入口要求分析范围内至少存在一个经典环注解 |
| `hexagonal_and_onion_must_not_be_mixed` | 同一个 ArchUnit 分析范围内禁止同时使用 Hexagonal 与 Onion 主架构风格 |

### FrameworkModuleRules

| 规则 | 作用 |
|------|------|
| `domain_must_not_depend_on_outer_layers` | `io.huahill.jfoundry.domain..` 不得依赖 application、适配器、Quarkus 构建期模块和 autoconfigure 包 |
| `application_must_not_depend_on_outer_layers` | `io.huahill.jfoundry.application..` 不得依赖适配器、Quarkus 构建期模块和 autoconfigure 包 |
| `domain_packages_should_be_onion_domain_ring` | `io.huahill.jfoundry.domain..` 必须标注 Onion 简化 `DomainRing` |
| `application_packages_should_be_onion_application_ring` | `io.huahill.jfoundry.application..` 必须标注 Onion 简化 `ApplicationRing` |
| `infrastructure_packages_should_be_onion_infrastructure_ring` | `io.huahill.jfoundry.infrastructure..`、`http..`、`web..`、`webmvc..`、`problem..` 下的适配器包必须标注 Onion 简化 `InfrastructureRing` |

这些规则只约束 jfoundry 自身的包。HTTP、Web 和 Problem Details 适配器与持久化、消息一样属于基础设施环，包括各运行时的适配器包；
Spring Boot 自动配置和 Quarkus deployment 模块是装配代码，不属于任何环。框架自身和每个运行时的集成测试模块都会在类路径上执行这组规则，
新增运行时适配器模块时要把它加入对应 `jfoundry-<runtime>-integration-tests` 的测试类路径，自检才能看到它。

### CqrsRules 与 HexagonalConventionRules

`CqrsRules` 只包含与具体主架构风格无关的 CQRS 命令、查询模型、处理器和派发器
位置及依赖规则，不再导入 Hexagonal 的 Port/Adapter 角色。Secondary Port 与 Secondary
Adapter 不应暴露 CQRS 入口模型这一规则属于 `HexagonalConventionRules`。因此 Onion 项目
可以组合环规则与通用 CQRS 规则，而不需要虚构 Hexagonal 角色。

`HexagonalConventionRules` 同时接受全局和能力内嵌的 `port.in` / `port.out` 包。它还禁止
Primary Port 依赖出站 Port 包，并禁止 Secondary Port 依赖入站 Port 包；两个方向共享的
模型应放在中立的应用能力包。这两条方向检查由
`hexagonalConventions()` 和 `hexagonalStrict()` 启用，Onion 入口不会导入。

Adapter 的方向包名是独立的项目约定。项目应在 `adapter.in` / `adapter.out` 与
`adapter.primary` / `adapter.secondary` 中选择一套，并以对应枚举值启用
`hexagonalAdapterPackageConvention(...)`。两套名称表达的是相同的 Primary/Secondary Adapter
角色；选择其一可避免别名成为混杂的包组织轴。该规则刻意不纳入 `hexagonalStrict()`，因为
Hexagonal 架构本身不强制任一包名；Onion 项目不使用该规则。

### AggregateRepositoryConventionRules

这组规则是可选约定，不会进入 `JFoundryRules.hexagonal()`、`onionSimple()` 等主架构入口。它同时识别直接继承 jMolecules `Repository` 和继承 jfoundry `AggregateRepository` 的接口，只守护明确的技术类型泄漏，不通过类名猜测某个返回值是不是读模型。

| 规则 | 作用 |
|------|------|
| `aggregate_repositories_must_not_expose_query_condition_types` | `AggregateRepository` 子接口方法签名和继承关系中禁止暴露 MyBatis-Plus `Wrapper`、Spring Data JPA `Specification` 等通用条件 API |
| `aggregate_repositories_must_not_expose_paging_types` | `AggregateRepository` 子接口禁止暴露 `Page`、`IPage`、`Pageable` 等分页 API |
| `aggregate_repositories_must_not_expose_persistence_service_types` | `AggregateRepository` 子接口禁止暴露 `BaseMapper`、`IService`、Spring Data Repository 等持久化服务或映射器 API |

启用方式：

```java
@ArchTest
ArchTests aggregateRepositoryRules = JFoundryRules.aggregateRepositoryConventions();
```

说明：

- 该规则不禁止业务具名方法，例如 `findCurrentOperation` 或 `findByBusinessKey`。这类方法是否属于命令侧聚合定位，需要项目按业务语义评审。
- 该规则不根据 `*View`、`*Summary`、`*Record`、`*Response`、`*DTO` 等后缀判断读模型，因为这些名称也可能是合法聚合或领域概念。
- 如果项目希望禁止应用层或领域层直接依赖 MyBatis-Plus `Wrapper`、本地历史框架 `Specification` 或其它条件对象，应在业务侧按自己的模块/包名补充本地 ArchUnit 规则，避免 JFoundry 对开源用户做过度假设。

### HexagonalUnitStructureRules

这组规则守护每个 `@Hexagon` 单元的内部结构，每条规则对应一个关注点，供驱动适配器遵循“只经入站契约
进入”策略的项目选用。它不会进入任何主架构入口，每条规则都可以单独启用，例如用反例证明其中一条。
完整语义见下文“Hexagonal 单元内部结构”一节。

| 规则 | 作用 |
|------|------|
| `drivingAdaptersUseOnlyTheInboundContract()` | 驱动适配器只经单元的入站契约依赖该单元 |
| `inboundContractStaysOutOfApplicationInternals()` | 默认只允许依赖契约包。传入 `options` 可指定本单元允许复用的领域值 |
| `applicationCorePackagesDeclareTheirRole()` | 每个应用核心包声明 `@Application` |
| `unitsMustNotDependOnTheCompositionRoot(options)` | 单元中的类不依赖组合根 |
| `applicationServicesStayNarrow(options)` | 应用服务的构造参数不超过配置的数量 |

全部启用时使用 `JFoundryRules.hexagonalUnitStructure(options)`。

## 架构风格入口

如果业务项目选择明确的架构风格，可使用显式主风格入口：

```java
@ArchTest
ArchTests onionRules = JFoundryRules.onionSimple();

@ArchTest
ArchTests onionClassicalRules = JFoundryRules.onionClassical();

@ArchTest
ArchTests hexagonalRules = JFoundryRules.hexagonalStrict();
```

- `JFoundryRules.onionSimple()`：基础守护规则 + Onion Simple 主风格入口。
- `JFoundryRules.onionClassical()`：基础守护规则 + Onion Classical 主风格入口。
- `JFoundryRules.hexagonalStrict()`：基础守护规则 + Hexagonal 主风格入口 + JFoundry Hexagonal 推荐落地约定；推荐业务项目使用。
- `JFoundryRules.hexagonal()`：基础守护规则 + jMolecules Hexagonal 主风格入口；适合只需要原生 Hexagonal 依赖规则、不需要 JFoundry 包名和类型形态约定的场景。
- `JFoundryRules.hexagonalConventions()`：只启用 JFoundry Hexagonal 推荐落地约定，可与自定义主架构规则组合使用。
- `JFoundryRules.hexagonalAdapterPackageConvention(...)`：守护所选的一套 Hexagonal Adapter 方向包名。
- `JFoundryRules.hexagonalUnitStructure(options)`：守护每个 `@Hexagon` 单元的内部结构，分别检查驱动适配器的访问边界和入站契约可依赖的类型。
- `JFoundryRules.hexagonalGuards()`、`hexagonalStrictGuards()`：保留基础与风格守护规则，不包含原生风格规则；严格入口还包含推荐落地约定。
- `JFoundryRules.onionSimpleGuards()`、`onionClassicalGuards()`：保留基础与风格守护规则，不包含原生风格规则。
- `JFoundryRules.hexagonal(options)`、`onionSimple(options)`、`onionClassical(options)`：整体角色检查加独立可配置的单元边界检查。
- `JFoundryRules.noMixedHexagonalAndOnion()`：单独启用 Hexagonal/Onion 互斥规则。

Hexagonal、Onion Simple 和 Onion Classical 主架构入口会在分析范围内完全没有对应架构注解时
直接失败，避免规则因没有匹配对象而空集通过。该守卫只要求所选风格至少被声明一次，不要求局部
分析范围必须同时包含所有角色或环。

若只想启用某一类底层规则，请直接使用 `PersistenceRules`、`ValueObjectRules` 或
`ArchitectureStyleRules` 等具体规则类；`JFoundryRules` 只提供主架构风格入口。

## jMolecules 官方 DDD 规则

`JFoundryRules.jmoleculesDdd()` 聚合 `jmolecules-archunit` 提供的 DDD 原生规则：

- `JMoleculesDddRules.aggregateReferencesShouldBeViaIdOrAssociation()` —— 聚合之间只能通过 Id 或 Association 引用，避免直接对象引用导致的边界穿透
- `JMoleculesDddRules.valueObjectsMustNotReferToIdentifiables()` —— 值对象不得引用具备身份的实体或聚合

jMolecules 原生架构规则不再通过一个混合入口暴露，而是随 `JFoundryRules.hexagonal()`、`JFoundryRules.hexagonalStrict()`、
`JFoundryRules.onionSimple()` 或 `JFoundryRules.onionClassical()` 进入对应主风格入口。

> 说明：`jmolecules-archunit` 的版本由 `jmolecules-bom` 统一管理，业务侧无需在 pom 中单独声明。

## 架构单元

jMolecules 架构单元是标注了 `@Module`、`@Hexagon`、`@Onion`、`@Layered` 或自定义
`@ArchitecturalUnit` 注解的包及其子包。现有无参入口保留 jMolecules 原生行为：

- 单元内部应用角色依赖规则。
- 单元之间的引用同时要求引用方角色获准跨单元访问，并且目标单元暴露被引用角色。
- 所有单元之外的代码只能引用目标单元暴露的类型。
- 单元边界规则不限制单元内部指向所有单元之外代码的引用。
- 没有声明单元时，角色规则检查整个分析范围。jfoundry 自身的包不声明单元。

| 风格 | 默认可引用其他单元的角色 | 默认对外暴露的角色 |
|---|---|---|
| Onion Simple 与 Onion Classical | 基础设施环 | 基础设施环 |
| Hexagonal | Secondary Adapter | Primary Adapter |

组合根由项目确定，jfoundry 不自动识别。架构单元继续使用原生注解，包括 `exposes` 和
`refersVia` 声明。`ArchitectureStyleRules.hexagonal_and_onion_must_not_be_mixed` 始终检查
整个分析范围，不因架构单元而放宽。

### 分开检查角色依赖和单元边界

将 `hexagonalStrictGuards()` 或 `hexagonalGuards()`、`onionSimpleGuards()`、
`onionClassicalGuards()` 与对应的选项重载组合。选项重载包含两部分：

1. 关闭单元解析，在**完整分析范围**上应用默认角色依赖规则。
2. 使用传入选项检查单元边界，包括范围、引用方和暴露角色。

传入选项只影响第二部分，不改变第一部分默认的角色查找方式和 Hexagonal 校验深度。
选项不能为 `null`。从边界范围排除的类型仍接受角色检查。
`hexagonalStrict()` 等价于严格守护规则加原生风格规则，行为保持不变。

分析范围应覆盖整个应用，仅通过边界选项排除组合根和显式选择的端口签名模型。
缩小 `@AnalyzeClasses` 会让被移除类型退出所有检查；对未拆分的
`JMoleculesArchitectureRules.ensureHexagonal(options)` 设置范围也会缩小它的角色检查。

在拆分的 Hexagonal 用法中，由调用单元的应用代码发起跨单元调用，并在调用单元上明确允许
应用角色访问其他单元，例如：

```java
@org.jmolecules.architecture.hexagonal.Hexagon(
        exposes = org.jmolecules.architecture.hexagonal.Hexagon.Exposure.PRIMARY_PORTS,
        additionallyRefersVia = org.jmolecules.architecture.hexagonal.Hexagon.Referrer.APPLICATION)
package com.example.app.order;
```

目标单元暴露主要端口。边界选项 `withReferrers(Hexagon.Referrer.APPLICATION, ...)` 或
`withDirectApplicationAccess()` 也可允许应用角色引用；后者还会开放应用角色的暴露。
Onion 项目使用对应的单元声明或 `OnionVerificationOptions`，应用层协作需要应用环暴露。
Onion 领域环不能对其他单元暴露。

拆分入口比原生按单元检查更严格：次要适配器引用另一个单元的主要端口会违反整体角色规则。
若项目选择原生规则支持的适配器间接调用方式，需要使用原生带范围规则，并补足被排除类型失去的
角色检查；拆分入口不支持这种调用方式。

```java
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests;
import com.tngtech.archunit.lang.ArchRule;
import io.huahill.jfoundry.test.archunit.JFoundryRules;
import org.jmolecules.archunit.HexagonalVerificationOptions;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;

@AnalyzeClasses(packages = "com.example.app", importOptions = DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest
    static final ArchTests guards = JFoundryRules.hexagonalStrictGuards();

    @ArchTest
    static final ArchRule hexagonal = JFoundryRules.hexagonal(HexagonalVerificationOptions.defaults()
            .withScope(resideOutsideOfPackage("..boot..")
                    .and(resideOutsideOfPackage("..application.order.port.in.model.."))));
}
```

示例中的模型包是项目确定的排除项，不是通用包名约定。在 jMolecules ArchUnit 0.34.0 中，
位于 `@Application` 包的更深子包中的记录类型不具备自己的角色。`PRIMARY_PORTS` 暴露不会
同时暴露这些记录类型，追加应用角色暴露也不会让未标注的记录类型对外可见。应从边界检查中
排除明确选择的参数和结果模型，并通过项目规则将跨单元访问目标限制为声明的端口及选定的契约
模型。不要为了消除模型违规而排除整个应用包。Onion Simple 和 Classical 的测试夹具也验证了
未标注角色的签名模型无法被暴露的行为。

项目应断言每个预期单元都已声明。两个单元互相调用会形成包级循环，应记录该决策，并在各单元
内部检查包循环；不要使用拒绝既定协作关系的全局包切片无环规则。这些检查证明依赖方向和暴露
范围，不证明数据所有权或语义独立性。

### Hexagonal 单元内部结构

可选的 `hexagonalUnitStructure(options)` 分别检查驱动适配器的访问边界和入站契约可依赖的类型。
默认使用契约自己的标识符和枚举，由应用服务转换成领域类型。检查也覆盖没有角色的类型。

同一单元内，若业务含义和生命周期一致，可以用
`.allowInboundDomainValues(OrderId.class, Price.class, Currency.class)` 逐个声明允许复用的类型。
目标必须是本单元 `..domain..` 包中的枚举或 jMolecules `Identifier`、`ValueObject` 的实现。
适配器和出站端口包不在允许范围内。入站命令的工厂方法可以接收字符串并构造指定的标识符，
驱动适配器直接调用该标识符的工厂方法仍会失败。单独检查契约依赖可使用
`HexagonalUnitStructureRules.inboundContractStaysOutOfApplicationInternals(options)`。

在端口接口上保留 `@PrimaryPort` 和 `@SecondaryPort`。`hexagonalConventions()` 的接口检查选取直接
标注角色的类型。端口专属的记录类型可以通过所在包声明同一角色，前提是包内类型的职责一致。
例如，只有出站端口返回的记录可以放在该端口的 `port.out` 包中，在 `package-info.java` 上声明
`@SecondaryPort`。为包指定方向前，先检查共享模型及其字段类型的归属。按 jMolecules 默认的角色
查找方式，子包需要分别声明角色。部分 JFoundry 约定检查还会查找父包。

分析范围中每个标注 `@Hexagon` 的包是一个单元；嵌套在另一个单元里的单元单独检查。对每个单元，
规则检查：

- **驱动适配器只经单元的入站契约依赖该单元。** 驱动适配器是位于 `..adapter.in..` 或
  `..adapter.primary..` 包中的类，或在自身或所在包上标注了 `@PrimaryAdapter` 的类，与它位于哪里
  无关。入站契约包含单元入站端口包（`..port.in..`、`..ports.in..`、`..port.inbound..`、
  `..ports.inbound..`、`..usecase..`、`..usecases..`）中的类型、这些类型经契约包到达的类型、以
  `.view` 结尾的包中的读模型，以及以 `.failure` 结尾的包中的整套失败词汇。没有被任何入站端口
  到达的读模型保持私有。
- **入站契约默认拥有独立词汇。** 入站端口包、`.view` 和 `.failure` 包中的每个类型，在受检单元内只能依赖
  契约类型和明确指定的本单元领域值。领域包、适配器包和出站端口包即使以 `.view` 或 `.failure` 结尾也不属于入站契约。
  检查覆盖所有直接依赖，包括方法体中的依赖和未公开的读模型。即使还没有调用方，返回未指定领域标识符的
  端口也会报违规。受检单元外的类型（如 JDK 类型）不在这条规则的检查范围内。
- **每个应用核心包都声明 `@Application`。** 应用核心包位于单元的 `..application..` 或 `..app..`
  包之下，且不包含适配器、入站契约和出站端口。只有 `package-info` 的包不需要角色。
- **应用服务的构造参数不超过配置的数量**，默认为 7。记录类型、异常、编译器生成的类、非静态
  成员类，以及应用核心之外的类不参与度量。
- **单元中的类不依赖组合根**，前提是声明了组合根。

```java
@AnalyzeClasses(packages = "com.example.app", importOptions = DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest
    static final ArchRule unitStructure = JFoundryRules.hexagonalUnitStructure(
            HexagonalUnitStructureOptions.builder()
                    .compositionRoot("com.example.app.boot..")
                    .maxConstructorParameters(7)
                    .build());
}
```

依赖指 ArchUnit 记录的依赖，除调用外还包括参数类型、返回类型和字段类型。组合根使用 ArchUnit 包
标识符，并且必须位于所有单元之外；不声明时，最后一条检查不参与。分析范围要包含单元根包及其
`package-info`，否则找不到任何单元。

每一部分在找不到检查对象时都会失败而不是通过：分析范围中没有 `@Hexagon` 单元、驱动适配器、入站
契约、应用核心包或应用服务时，规则会报告缺少什么。这只证明规则是活的：项目应保留自己的数量下限
断言，例如驱动适配器的数量，避免包被改名后检查范围悄悄缩小。该规则不替代角色规则和
`hexagonalStrictGuards()`；次要适配器、单元之间的引用、单元内部的包循环，以及单元内各能力之间的
协作，仍由这些规则和项目规则负责。

## 精细控制

如果只想启用某一组规则：

```java
@ArchTest
ArchRule noTransactionalInPersistence = PersistenceRules.persistence_repository_must_not_use_transactional;

@ArchTest
ArchTests valueObjectRules = ArchTests.in(ValueObjectRules.class);

@ArchTest
ArchTests aggregateRepositoryRules = JFoundryRules.aggregateRepositoryConventions();
```

## Maven 依赖

从 1.x 升级到 2.0 时，将测试依赖 `jfoundry-architecture-test` 改为 `jfoundry-test-support`。保留 `test` 作用域，Java 包名和导入语句保持不变。

```xml
<dependency>
    <groupId>io.github.huahill</groupId>
    <artifactId>jfoundry-test-support</artifactId>
    <scope>test</scope>
</dependency>
```
