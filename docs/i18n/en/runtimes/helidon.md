# Helidon MP Runtime Integration

`jfoundry-helidon` composes JFoundry's runtime-neutral contracts with the supported Helidon MP version. It is a
portable CDI/Jakarta runtime integration, not a Spring Boot starter and not a Quarkus extension.
Keep Helidon, CDI, JTA, JAX-RS, and Hibernate APIs outside domain and application code.

Its transaction, JTA domain-event coordination, and JAX-RS HTTP logging reuse the portable
`jfoundry-transaction-jta`, `jfoundry-domain-event-jta`, `jfoundry-web-jaxrs`, and
`jfoundry-restclient-jaxrs` implementations. Distributed-lock annotation keys reuse `jfoundry-lock-el`.
Helidon-owned runtime classes remain the public CDI/provider entry points and retain portable-extension,
service-loading, scheduling, logging, and Native Image behavior. Applications select the Helidon runtime
modules rather than assembling these shared implementation modules.

See the [compatibility matrix](../../../release/compatibility.md) for the supported platform line. The
owning runtime BOM supplies the exact Helidon patch version used by each release.

## Dependency Composition

Import the Helidon BOM before the core JFoundry BOM, using the same JFoundry version for both. The Helidon BOM manages
the selected Helidon platform ecosystem, Helidon module versions, and its narrow Jackson annotations compatibility
alignment. It imports `jfoundry-jakarta-dependencies` for the portable Jakarta adapters:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.github.huahill</groupId>
            <artifactId>jfoundry-helidon-dependencies</artifactId>
            <version>${jfoundry.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
        <dependency>
            <groupId>io.github.huahill</groupId>
            <artifactId>jfoundry-dependencies</artifactId>
            <version>${jfoundry.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

Then select only the capabilities the application needs:

| Capability | JFoundry artifact | Application-provided Helidon capability |
|---|---|---|
| CDI transactions | `jfoundry-transaction-helidon` | Helidon MP server and JTA CDI integration |
| Local domain-event dispatch | `jfoundry-domain-event-helidon` | Helidon MP server and JTA CDI integration |
| Automatic aggregate event collection | `jfoundry-domain-event-persistence-bridge-helidon` | `jfoundry-domain-event-helidon` and a persistence adapter |
| Aggregate persistence context and technical audit | `jfoundry-persistence-helidon` | Helidon MP server and JTA CDI integration |
| JPA aggregate persistence | `jfoundry-persistence-jpa-helidon` | CDI JPA/Hibernate integration, datasource, and persistence unit |
| RFC 9457 JAX-RS responses and inbound logging | `jfoundry-web-helidon` | Helidon MP server; Bean Validation for request-validation mapping |
| Outbound REST Client logging | `jfoundry-restclient-helidon` | Included Helidon MicroProfile REST Client |
| Kafka message delivery | `jfoundry-messaging-kafka-helidon` | Kafka broker at the configured bootstrap servers |
| RabbitMQ message delivery | `jfoundry-messaging-rabbitmq-helidon` | RabbitMQ broker at the configured host |
| Outbox scheduling and dispatch | `jfoundry-outbox-helidon` | an `OutboxMessageStore` and a real `MessageSender` |
| Domain Event to Outbox composition | `jfoundry-domain-event-outbox-helidon` | Domain Event runtime, Outbox runtime, an `OutboxMessageStore`, and a real `MessageSender` |
| JPA Outbox store | `jfoundry-outbox-jpa-helidon` | JPA capability and application migration |
| JPA Inbox store | `jfoundry-inbox-jpa-helidon` | JPA capability and application migration |

No capability module implicitly adds JPA, Outbox, Inbox, a database, or a broker client.

## Transactions And Domain Events

`jfoundry-transaction-helidon` exposes `TransactionRunner` through portable CDI and maps all six
`TransactionPropagation` modes to Jakarta Transactions. Timeout is supported for transactions it
creates. Transaction name and read-only options have no portable Jakarta Transactions equivalent and
are rejected rather than ignored.

How aggregates record domain events is described in [Domain Events](../modeling/domain-event.md).

`jfoundry-domain-event-helidon` adds a CDI interceptor to JFoundry `@ApplicationService` beans.
`DomainEventContext.register(...)` is legal only inside that interceptor scope; outside it fails
immediately. For events registered in an active JTA transaction, Outbox dispatchers run in
`beforeCompletion` and ordinary CDI dispatchers run only after a successful commit. The interceptor
does not dispatch those transaction-bound events. Outside a transaction, it dispatches the full batch
after the outermost successful application-service invocation and discards events when that
invocation fails. The boundary is synchronous; it does not support reactive return types.

## JPA, Outbox, And Inbox

`jfoundry-persistence-helidon` supplies the transaction-bound aggregate persistence context and the
replaceable UTC technical-audit default. `jfoundry-persistence-jpa-helidon` adds recognized
Hibernate connection and query-timeout failure translation to `ExternalAccessException`. Its
`EntityManager` is supplied by the Helidon application.

The JPA adapter resolves the entity manager delegate inside the current JTA transaction.
Outbox, Inbox, Workflow, and Idempotency use JDBC and automatically include `jfoundry-schema-helidon`
for read-only startup schema verification (`MANUAL` mode by default) before background workers start.
Migrate the tables as described in [reliable messaging](../capabilities/reliable-messaging.md) and
[Framework Schema Management](../persistence/schema-management.md).

`jfoundry-outbox-helidon` produces the `OutboxDispatcher` service port and starts `JdkOutboxWorker`
when the store and broker sender are available. The worker is on by default; set
`jfoundry.outbox.dispatcher.enabled=false` only for recorder-only processes.

The worker properties match the runtime-neutral Outbox behavior: `interval` defaults to `5s`,
`batch-size` to `50`, `max-retries` to `5`, `backoff-base` to `1s`, and `backoff-max` to `5m`.

The generic Outbox module does not provide Domain Event beans. Add
`jfoundry-domain-event-outbox-helidon` for the optional Domain Event-to-Outbox dispatcher and
externalization producer. Add `jfoundry-domain-event-persistence-bridge-helidon` separately when
aggregate persistence should automatically register `EventRecordable` aggregates in the Domain
Event context. These are explicit compositions; Domain Event-only and generic Outbox-only
applications remain independent.

## Kafka And RabbitMQ Message Delivery

Add `jfoundry-messaging-kafka-helidon` or `jfoundry-messaging-rabbitmq-helidon` to provide a
replaceable Helidon `MessageSender`. Helidon has no SmallRye or Vert.x messaging stack, so these
adapters use the native `kafka-clients` producer and RabbitMQ `amqp-client`. Do not add both modules
on the same classpath: each registers a CDI `@Alternative` `MessageSender` at priority `1`, and two
enabled alternatives of the same type are ambiguous. To replace the selected default, declare an
application `MessageSender` as an enabled `@Alternative` with a priority greater than `1`.

```xml
<dependency>
    <groupId>io.github.huahill</groupId>
    <artifactId>jfoundry-messaging-kafka-helidon</artifactId>
</dependency>
```

```properties
jfoundry.messaging.kafka.bootstrap-servers=localhost:9092
jfoundry.messaging.kafka.send-timeout=1s
```

The Kafka adapter creates a native producer and waits for broker acknowledgement.
`MessageSender.send(...)` sets the Kafka topic and key from the outbound message, copies bounded
propagation entries as Kafka headers, and maps failures to `SendResult`.

```xml
<dependency>
    <groupId>io.github.huahill</groupId>
    <artifactId>jfoundry-messaging-rabbitmq-helidon</artifactId>
</dependency>
```

```properties
jfoundry.messaging.rabbitmq.host=localhost
jfoundry.messaging.rabbitmq.port=5672
jfoundry.messaging.rabbitmq.username=guest
jfoundry.messaging.rabbitmq.password=guest
```

The RabbitMQ adapter connects lazily on the first send and opens a channel per publish. `topic` maps
to the exchange and `payloadKey` maps to the routing key; a null key becomes an empty routing key.
Propagation entries are copied as AMQP headers.

These adapters are explicit Helidon modules. They are not part of the Helidon Native Image or
PostgreSQL/JTA middleware verification.

## Web Integration

`jfoundry-web-helidon` maps JFoundry application and domain exceptions to RFC 9457
`application/problem+json` JAX-RS responses. It keeps Helidon's ordinary handling for unknown
exceptions and unrelated HTTP failures; the adapter is not a replacement for the application's
general JAX-RS error policy. Problem messages localize through classpath `messages*.properties`
bundles first and the framework `jfoundry-problems` catalog second, keyed by the request's
`Accept-Language`; see [Web](../capabilities/web.md) for the code-and-arguments contract. The
runtime-neutral contract and the dependency choices for all
supported runtimes are in [Web](../capabilities/web.md).

It does not configure security. A Helidon security adapter that owns authentication and authorization
can render its own `401` or `403` descriptor with `ProblemDetailsRenderer.render(...)`. Extension
values preserve JSON scalar, array, and object types across the runtime adapters.

For request validation, add `helidon-microprofile-bean-validation`. The JFoundry mapper converts only
constraint violations rooted in a JAX-RS resource input into
`urn:jfoundry:problem:request-validation`; it never accesses or returns rejected values. Return-value
violations and validation failures from internal CDI services are rethrown so Helidon retains its
server-error handling. Applications that accept JSON request bodies must also select a Jersey JSON
provider, such as `jersey-media-json-binding` for JSON-B.

The same Web module registers a JAX-RS request/response filter and reader/writer interceptors for
diagnostic logging. Inbound logging uses `jfoundry.web.helidon.logging.level`, defaulting to `NONE`.
Layout uses `jfoundry.web.helidon.logging.format`, defaulting to `HUMAN`.
Enabled events use `INFO` for `io.huahill.jfoundry.http.helidon.HttpLoggingProvider`.

`jfoundry-restclient-helidon` includes `helidon-microprofile-rest-client` and automatically registers
the JFoundry provider with every MicroProfile REST Client builder. Outbound logging uses
`jfoundry.web.rest-client.logging.level`, defaulting to `NONE`, and `jfoundry.web.rest-client.logging.format`,
defaulting to `HUMAN`. Included headers use `jfoundry.web.helidon.logging.included-headers` inbound
and `jfoundry.web.rest-client.logging.included-headers` outbound; a configured list replaces the
diagnostic default, and `*` includes every header after redaction. This integration is verified on the JVM.
Helidon's supported 4.5.x REST Client
Native Image substitution is not compatible with the current GraalVM 25 baseline, so Native REST
Client logging is not a release support claim. Spring `WebClient` is not supported.

URI queries, user information, and fragments are never logged. Sensitive headers and nested JSON
fields are redacted case-insensitively, and body capture is capped at the configured body-byte limit,
8 KiB by default. Each logging site shares one limit between request and response bodies; configure
`jfoundry.web.helidon.logging.max-body-bytes` inbound or
`jfoundry.web.rest-client.logging.max-body-bytes` outbound, with values clamped into 1 through 65536.
Client duration ends when
response headers arrive, while body logs appear after consumption or close. Jakarta REST has no
portable transport-failure callback, so this adapter does not depend on Helidon-private hooks to
claim Spring-equivalent failure logging. It also does not translate a non-success response into
`HttpResponseException` or a transport failure into `HttpRequestException`; those types belong to
Spring `RestClient`.

## Request Correlation

`jfoundry-web-helidon` registers a pre-matching request/response provider at `Priorities.USER - 300`,
before the diagnostic HTTP provider. It validates or generates `X-Request-Id`, stores the request context,
writes the response header by default, and exposes `RequestCorrelationContext.current()`. Configure
`jfoundry.web.helidon.request-correlation.enabled`, `header-name`, `accept-incoming`, `write-response`,
`maximum-length` (36-64), and comma-separated `excluded-paths` with Ant-style `*`, `**`, and `?` patterns.
Helidon MP's guaranteed facade is `System.Logger`, which has no standard MDC or thread-context API, so
arbitrary application log records do not receive an automatic `request_id` field; include it explicitly from
the request context. The provider restores request-thread state in the terminal response callback.

## Verification

Helidon middleware and Native Image claims are validated by the direct Helidon integration-test
module. Native JTA/JPA limitations and the accepted CDI/Web scope are recorded in the
[compatibility matrix](../../../release/compatibility.md).

```bash
JAVA_25_HOME=/path/to/java-25 \
GRAALVM_HOME=/path/to/graalvm-25 \
bash scripts/verify-runtime-ci.sh helidon
```

## Deferred Integrations

RocketMQ delivery is not a supported Helidon composition. Helidon persistence, Outbox, and Inbox use
JPA rather than MyBatis-Plus. JVM Redisson locking is provided by `jfoundry-lock-redisson-helidon`;
the Helidon Native Image does not include Redisson.
Do not reuse Spring or Quarkus runtime adapters in a Helidon application. Add an application-owned
adapter only when its client lifecycle and delivery semantics are verified for the selected Helidon
release.
