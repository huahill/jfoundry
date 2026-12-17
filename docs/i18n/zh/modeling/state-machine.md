# 领域状态机

当多个业务行为共用生命周期规则时，可以在聚合旁定义状态转换表。简单的聚合可以直接校验前置条件。
转换表只负责判断，当前状态由聚合持有并更新。转换表不依赖运行时、存储和调度组件。

## 声明转换规则

以下示例使用 `jfoundry-domain` 的 `io.huahill.jfoundry.domain.statemachine` 包和
`io.huahill.jfoundry.domain.specification.Specification` 规约。

```java
enum State { OPEN, SHIPPED, CANCELLED }
enum Event { SHIP, CANCEL }
record Facts(boolean paid, boolean held) {}

static final Specification<Facts> PAID = Facts::paid;
static final Specification<Facts> HELD = Facts::held;
static final StateMachine<State, Event, Facts> ORDERS =
        StateMachineBuilder.<State, Event, Facts>builder()
                .from(State.OPEN).on(Event.SHIP)
                    .when("order.payment.required", PAID)
                    .when("order.on.hold", HELD.not())
                    .to(State.SHIPPED)
                .from(State.OPEN).on(Event.CANCEL).to(State.CANCELLED)
                .build();
```

每个起始状态与事件的组合只能定义一次，即使条件不同，构建时也会拒绝重复定义。
省略条件表示该起始状态下允许执行此事件。多个条件按声明顺序判断，遇到第一个失败条件就返回它的错误码。
组合规约 `PAID.and(HELD.not())` 只有一个判断结果。需要区分失败原因时，像示例一样分别声明具名条件。
匿名条件默认使用 `statemachine.condition.rejected`。

## 应用转换结果

聚合先校验其他输入，再通过 `state = ORDERS.fire(state, Event.SHIP, facts)` 更新状态。
未定义的转换抛出 `DomainStateException`，错误码为 `statemachine.transition.undefined`。
条件不满足时抛出 `DomainRuleViolationException`，携带对应的错误码。使用方在消息目录中提供译文。
用 `tryFire` 获取包含可选拒绝码的判断结果，用 `canFire` 或 `availableEvents` 预览允许的事件。
规约自身抛出的异常会继续传播。条件应在内存中求值，避免副作用。

共享转换表时，键的相等性应保持稳定，规约应保证线程安全。构建器和可变聚合由单个线程使用。
预览结果可能过期。执行命令时，在写事务中重新加载聚合、核对操作归属、重新判断，再按项目的并发控制策略保存。
触发转换的事件是模型输入。如果状态变化构成需要发布的业务事实，由聚合另行记录[领域事件](domain-event.md)。

## 验证和可视化

`transitions()` 按声明顺序提供不可变的转换表。`reachableFrom(initial)` 包含起始状态，沿转换路径遍历时不会执行规约。
按合法入口分别对照预期可达状态，考虑历史数据恢复路径，再单独测试条件组合。
当状态和事件都用枚举表示时，测试中可使用 `jfoundry-architecture-test` 提供的
`io.huahill.jfoundry.test.StateMachineDiagram.mermaid(ORDERS)`，按枚举名称生成结构图。
