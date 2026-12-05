# 升级到 1.9.0

## 架构注解

1.9.0 直接删除 16 个 JFoundry 架构注解别名，以及 `jfoundry-hexagonal`、`jfoundry-onion` 和
`jfoundry-cqrs` 三个制品，不经过弃用版本。这是不兼容变更；由于已知使用方较少，项目将其记录为
通常要求升级主版本的兼容性政策的例外。架构注解统一使用 jMolecules 原生注解。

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
