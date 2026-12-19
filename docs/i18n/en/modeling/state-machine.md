# Domain state machines

Use a transition table when multiple behaviors share lifecycle rules. A simple aggregate can keep
a local check. The table belongs in the domain alongside the aggregate. It has no runtime, storage
or scheduling dependencies. The aggregate owns the current state and applies each accepted change.

## Declare the rules

The example uses `io.huahill.jfoundry.domain.statemachine` from `jfoundry-statemachine-core` and
`io.huahill.jfoundry.domain.specification.Specification` from `jfoundry-domain-core`.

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

Each source and event identifies exactly one edge. Duplicate keys fail at build time, even with
different conditions. An edge without conditions always permits the event from its source.
Named conditions run in order until the first failure. A compound specification such as
`PAID.and(HELD.not())` yields one decision and one rejection code. Use separate conditions to
distinguish failures. The unnamed overload uses `statemachine.condition.rejected`.

## Apply a decision

Inside the aggregate, validate other inputs first, then assign
`state = ORDERS.fire(state, Event.SHIP, facts)`. An undefined edge raises `DomainStateException`
with code `statemachine.transition.undefined`. A failed guard raises `DomainRuleViolationException`
with its code. Provide translations in the consuming application's message catalog.
Use `tryFire` for a decision with an optional rejection code, or `canFire` and `availableEvents`
for previews. Exceptions thrown by a specification propagate. Keep conditions pure and in memory.

Use stable keys and thread-safe specifications for a shared table. The builder and mutable aggregates
are thread-confined. A preview may go stale. Reload the aggregate, check operation ownership and
re-evaluate the command in the write transaction. Use the project's concurrency control at save time.
A trigger is an input to the model. Record a [domain event](domain-event.md) separately when a change
is a business fact worth publishing.

## Verify and visualize

`transitions()` exposes an immutable table in declaration order. `reachableFrom(initial)` includes
the initial state and follows edges without evaluating conditions. Compare it with the expected
set for each valid entry point, including any legacy restoration paths. Exercise guard combinations
separately. For enum keys, `io.huahill.jfoundry.test.StateMachineDiagram.mermaid(ORDERS)` from
`jfoundry-architecture-test` renders the structural graph using enum names in tests.

## Explaining a decision without a transition

A specification answers one yes-or-no question. A requirement pairs that specification with a rejection code for a particular decision. When several checks apply to a command or query, share one ordered list and evaluate it on an immutable snapshot.

```java
import io.huahill.jfoundry.domain.specification.Requirement;

record Access(boolean suspended, boolean verified) {}
List<Requirement<Access>> requirements = List.of(
        Requirement.of("suspended", access -> !access.suspended()),
        Requirement.of("unverified", Access::verified));
var reason = Requirement.firstRejection(new Access(true, false), requirements);
// Optional.of("suspended")
```

The first failed specification wins. Passing every check or supplying an empty list returns an empty optional. Rule exceptions propagate. State machine conditions implement the same interface and use the same evaluation order.

The application loads authorized facts, treats missing evidence explicitly, and translates the result into the actions a caller can see. Recheck on command execution inside the appropriate concurrency boundary. Keep storage, remote calls and message localization outside specifications.
