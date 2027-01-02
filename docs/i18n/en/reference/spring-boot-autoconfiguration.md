# Spring Boot Auto-configuration

This is lookup material for Spring Boot entry points, configuration properties, and bean conditions.
For behavioral contracts, start with [capabilities](../capabilities/aggregate-persistence.md); for
technology-specific setup, use the [implementation guides](../runtimes/spring-boot.md).

## Starter Entry Points

| Starter | Adds | Does not add |
|---------|------|--------------|
| `jfoundry-spring-boot-starter` | Minimal Spring Boot baseline for jfoundry capability starters | Transaction integration, Outbox, Inbox, persistence, broker clients |
| `jfoundry-transaction-spring-boot-starter` | Spring `TransactionRunner` integration | A transaction manager; it adapts one supplied by Spring Boot or the application |
| `jfoundry-observability-spring-boot-starter` | Micrometer Observation for eligible Outbox, Inbox, and lock operations | A telemetry exporter, collector, or direct OpenTelemetry decorator |
| `jfoundry-lock-redisson-spring-boot-starter` | Distributed lock core, Spring `@DistributedLock` interception, Redisson adapter, Redisson Spring Boot starter | Outbox, Inbox, broker delivery |
| `jfoundry-domain-event-spring-boot-starter` | Domain event dispatch, including publication through Spring `ApplicationEventPublisher` | Outbox persistence or broker delivery |
| `jfoundry-restclient-spring-boot-starter` | Outbound Spring `RestClient` support and configurable HTTP logging | Inbound Web MVC ProblemDetail handling |
| `jfoundry-messaging-spring-boot-starter` | Messaging SPI, Jackson payload serializer, and Spring messaging runtime | Any `MessageSender` or broker client |
| `jfoundry-messaging-kafka-spring-boot-starter` | Kafka `MessageSender` adapter, selected after Boot creates `KafkaOperations` | Outbox store |
| `jfoundry-messaging-rabbitmq-spring-boot-starter` | RabbitMQ `MessageSender` adapter | Outbox store |
| `jfoundry-messaging-rocketmq-spring-boot-starter` | RocketMQ `MessageSender` adapter | Outbox store |
| `jfoundry-outbox-spring-boot-starter` | Generic Outbox core, `OutboxTemplate`, and the JDK dispatch worker | Domain Event, Outbox table store |
| `jfoundry-domain-event-outbox-spring-boot-starter` | Domain Event, generic Outbox, persistence bridge, and Domain Event-to-Outbox auto-configuration | — |
| `jfoundry-outbox-jpa-spring-boot-starter` | Outbox capability plus the JDBC store on the JPA connection | Database migration execution |
| `jfoundry-outbox-mybatis-plus-spring-boot-starter` | Outbox capability plus the JDBC store on the MyBatis-Plus connection | Database migration execution |
| `jfoundry-inbox-spring-boot-starter` | Inbox core and `InboxTemplate` | Inbox table store |
| `jfoundry-inbox-jpa-spring-boot-starter` | JDBC Inbox store on the JPA connection | Database migration execution, claim support for database products other than PostgreSQL and MySQL |
| `jfoundry-inbox-mybatis-plus-spring-boot-starter` | JDBC Inbox store on the MyBatis-Plus connection | Database migration execution |
| `jfoundry-persistence-jpa-spring-boot-starter` | jfoundry JPA adapter for one managed entity graph per aggregate, shared Spring transaction persistence context, Spring Boot JPA runtime | Detached aggregate merge, manual multi-table or multi-graph synchronization algorithms, Outbox and Inbox stores |
| `jfoundry-persistence-mybatis-plus-spring-boot-starter` | Business MyBatis-Plus persistence entry point: base auto-configuration, shared persistence runtime support, the MyBatis-Plus Boot starter, and the default technical audit handler | Outbox/Inbox stores |
| `jfoundry-webmvc-spring-boot-starter` | Web MVC `ProblemDetail` exception handling and disabled-by-default inbound Servlet HTTP logging | Messaging, Outbox, Inbox, outbound `RestClient` support |

## Configuration Properties

| Property | Default | Effect |
|----------|---------|--------|
| `jfoundry.lock.annotation.enabled` | `true` | Enables `@DistributedLock` advisor when a `DistributedLockClient` bean exists. |
| `jfoundry.domain.event.dispatch.outbox.enabled` | `false` | Enables Outbox-backed domain event dispatch when a `DomainEventOutboxRecorder` bean exists. |
| `jfoundry.schema.table-prefix` | `jfoundry_` | Unified SQL table prefix for all framework JDBC tables (`<prefix>workflow*`, `<prefix>outbox_message`, `<prefix>inbox_message`, `<prefix>idempotency_record`, `<prefix>schema_history`). Replaces removed per-capability `table-prefix` / `table-name` properties. |
| `jfoundry.schema.migration.mode` | `MANUAL` | Global framework schema mode: `MANUAL` (read-only), `AUTO_SAFE`, or `AUTO` (requires optional `jfoundry-schema-migrator-jdbc`). |
| `jfoundry.schema.validation.fail-on-recommended` | `false` | Whether missing `RECOMMENDED` schema objects (such as Workflow `V002` task indexes) block startup. |
| `jfoundry.schema.lock-timeout` | `30s` | Maximum wait duration for database advisory lock acquisition during migration. |
| `jfoundry.schema.statement-timeout` | `120s` | Maximum execution time per DDL statement during authorized migration. |
| `jfoundry.schema.capabilities.<cap>.migration.mode` | Global mode | Per-capability tightening-only override (`workflow`, `outbox`, `inbox`, `idempotency`). |
| `jfoundry.schema.capabilities.<cap>.validation.fail-on-recommended` | Global setting | Per-capability tightening-only strictness override. |
| `jfoundry.web.rest-client.logging.level` | `NONE` | Selects `NONE`, `BASIC`, `HEADERS`, or `FULL` logging for Spring Boot-managed outbound `RestClient.Builder` instances. |
| `jfoundry.web.rest-client.logging.format` | `HUMAN` | Selects `HUMAN` Feign-style `-->` / `<--` lines with bodies on one line and `END HTTP` closers, or `INLINE` one-line `key=value` events, for outbound `RestClient` logs. |
| `jfoundry.web.rest-client.logging.included-headers` | `accept`, `authorization`, `content-type`, `content-length`, `location`, `x-request-id` | Header names included in outbound `RestClient` logs at `HEADERS` or `FULL`. A configured list replaces the default. Use `*` to include every header after redaction. |
| `jfoundry.web.mvc.logging.level` | `NONE` | Selects `NONE`, `BASIC`, `HEADERS`, or `FULL` inbound Servlet HTTP logging. Enabled events are emitted at `INFO`. |
| `jfoundry.web.mvc.logging.format` | `HUMAN` | Selects `HUMAN` Feign-style `-->` / `<--` lines with bodies on one line and `END HTTP` closers, or `INLINE` one-line `key=value` events, for inbound Servlet HTTP logs. |
| `jfoundry.web.mvc.logging.excluded-paths` | `/actuator/health/**` | Ant-style application paths excluded from inbound Servlet HTTP logs. A configured list replaces the default. |
| `jfoundry.web.mvc.logging.included-headers` | `accept`, `authorization`, `content-type`, `content-length`, `location`, `x-request-id` | Header names included in inbound Servlet HTTP logs at `HEADERS` or `FULL`. A configured list replaces the default. Use `*` to include every header after redaction. |
| `jfoundry.outbox.dispatcher.enabled` | `true` | Whether this process runs the JDK Outbox worker for dispatch, recovery, and cleanup. Set `false` for recorder-only processes. |
| `jfoundry.outbox.dispatcher.interval` | `5s` | Fixed-delay interval between Outbox dispatch ticks. |
| `jfoundry.outbox.dispatcher.batch-size` | `50` | Maximum records claimed per dispatch run. |
| `jfoundry.outbox.dispatcher.max-retries` | `5` | Maximum dispatch attempts before dead-lettering. |
| `jfoundry.outbox.dispatcher.backoff-base` | `1s` | Initial retry backoff. |
| `jfoundry.outbox.dispatcher.backoff-max` | `5m` | Maximum retry backoff. |
| `jfoundry.outbox.recovery.interval` | `60s` | Recovery job interval. |
| `jfoundry.outbox.recovery.stuck-timeout` | `5m` | Age after which `DISPATCHING` rows are considered stuck. |
| `jfoundry.outbox.cleanup.interval` | `24h` | Cleanup job interval. |
| `jfoundry.outbox.cleanup.published-retention-days` | `7` | Retention for `PUBLISHED` rows. |
| `jfoundry.outbox.cleanup.dead-lettered-retention-days` | `30` | Retention for `DEAD_LETTERED` rows. |
| `jfoundry.outbox.cleanup.batch-size` | `1000` | Maximum rows deleted per cleanup batch. |

`DomainEventOutboxRecorderAutoConfiguration` (from the explicit Domain Event Outbox auto-configuration module) injects every application `DomainEventExternalizer<?>`
bean into the default recorder. Applications normally provide these mappings without replacing
`DomainEventOutboxRecorder`; a custom recorder remains an explicit full replacement.

## Auto-configuration Conditions

| Auto-configuration | Registers | Main conditions |
|--------------------|-----------|-----------------|
| `TransactionRunnerAutoConfiguration` | `SpringTransactionRunner` | `TransactionRunner` and `TransactionTemplate` are available, Spring Boot has configured a `PlatformTransactionManager`, and no existing `TransactionRunner` exists. |
| `DistributedLockAutoConfiguration` | `LockExecutor`, optional Redisson `DistributedLockClient`, optional `@DistributedLock` advisor | `jfoundry-lock-core` is present. Redisson adapter requires `RedissonClient`; annotation advisor requires `DistributedLockClient` and annotation support enabled. |
| `MicrometerObservationAutoConfiguration` | Micrometer advisor for original JFoundry operation beans | An `ObservationRegistry` is available (provided by Actuator when using the observability starter); Micrometer Observation and Spring AOP are present; plus at least one eligible Outbox, Inbox, or lock operation bean. |
| `DomainEventPersistenceAutoConfiguration` | Optional persistence bridge injector | `DomainEventContext`, `AggregatePersistenceObserverAware`, and `DomainEventAggregatePersistenceObserver` are on the classpath; the explicit bridge is therefore present. |
| `PersistenceFailureAutoConfiguration` | Default Spring `PersistenceFailureTranslator` and repository injector | `AbstractAggregateRepository`, Spring data-access exceptions, and `jfoundry-persistence-spring` are present; no user-defined translator. |
| `AggregatePersistenceContextAutoConfiguration` | Transaction-bound `AggregatePersistenceContext` and aware-repository injector | Persistence context SPI, Spring transaction support, and `jfoundry-persistence-spring` are present; no user-defined context. |
| `AuditStampingAutoConfiguration` | UTC `Clock`, empty `AuditActorProvider`, and `AuditStamping` | `jfoundry-persistence-core` is present; an application `Clock`, actor provider, or audit service takes precedence. |
| `MybatisPlusAuditAutoConfiguration` | `MybatisPlusAuditMetaObjectHandler` | MyBatis-Plus and the JFoundry MyBatis-Plus adapter are present, `AuditStamping` is available, and no application `MetaObjectHandler` exists. |
| `DomainEventDispatchAutoConfiguration` | `DomainEventScope`, `DomainEventContext`, dispatch interceptor, Spring event dispatcher | Application service and dispatcher types are present; dispatch properties allow the selected path. |
| `OutboxTemplateAutoConfiguration` | `PayloadSerializer`, `OutboxTemplate` | Jackson, an Outbox store, and no user-defined replacement for each bean are available. |
| `DomainEventOutboxRecorderAutoConfiguration` | Externalization resolvers, `DomainEventOutboxRecorder`, optional Domain Event Outbox dispatcher | The explicit Domain Event Outbox auto-configuration is selected and the required Outbox store/serializer dependencies are available; no user-defined replacement for each bean. |
| `KafkaMessageSenderAutoConfiguration` | `SpringKafkaMessageSender` | `KafkaOperations` class and bean exist; no existing `MessageSender`. |
| `RabbitMessageSenderAutoConfiguration` | `SpringRabbitMessageSender` | `RabbitTemplate` class and `RabbitOperations` bean exist; no existing `MessageSender`. |
| `RocketMessageSenderAutoConfiguration` | `SpringRocketMessageSender` | RocketMQ producer class and `MQProducer` bean exist; no existing `MessageSender`. |
| `MybatisPlusConnectionAutoConfiguration` | `JdbcConnectionAccess` | A single candidate `SqlSessionFactory` and the adapter are present. |
| `JpaConnectionAutoConfiguration` | `JdbcConnectionAccess` | A single candidate `EntityManagerFactory` and the adapter are present, with no existing connection access. |
| `OutboxJdbcAutoConfiguration` | `JdbcOutboxMessageStore` | JDBC store artifact and connection access are available, with no user store. |
| `InboxJdbcAutoConfiguration` | `JdbcInboxMessageStore` | JDBC store artifact and connection access are available, with no user store. |
| `WorkflowJdbcAutoConfiguration` | `JdbcWorkflowStore` | JDBC store artifact and connection access are available, with no user store. |
| `SchemaAutoConfiguration` | `SchemaManager`, `SchemaStatusRegistry`, `SchemaStartupVerifier`, optional `JdbcSchemaMigrator`, optional `HealthIndicator` & Micrometer `MeterBinder` | Single candidate `DataSource` and at least one `SchemaContractProvider` bean exist; verification runs after `DataSource`, Flyway, Liquibase, and Spring SQL initialization and before Workflow/Outbox workers start. |
| `OutboxDispatcherAutoConfiguration` | `BackoffStrategy`, `OutboxDispatcher`, `DefaultOutboxMaintenance`, `JdkOutboxWorker` | An Outbox store, message sender, and `TransactionRunner` exist. The worker starts unless `jfoundry.outbox.dispatcher.enabled=false`. |
| `InboxAutoConfiguration` | `InboxTemplate` | `InboxTemplate` is on the classpath and `InboxMessageStore` plus `TransactionRunner` beans exist. |
| `WebMvcProblemDetailAutoConfiguration` | `ProblemDetailsExceptionHandler` | Servlet Web MVC application and handler class are present; no existing JFoundry handler. It runs before Spring Boot Web MVC auto-configuration, causing Boot's generic problem-details handler to back off. |
| `WebMvcHttpLoggingAutoConfiguration` | `FilterRegistrationBean<HttpLoggingFilter>`, `JfoundryWebMvcProperties` | Servlet application and Filter APIs are present; no application `HttpLoggingFilter` or matching registration exists. `NONE` creates a disabled registration; enabled levels cover request, async, and error dispatches at `HIGHEST_PRECEDENCE + 20`. Health and application-configured paths are skipped before logging state or body capture is created. |
| `WebRestClientAutoConfiguration` | `RestClientCustomizer`, `JfoundryWebProperties` | Spring Boot RestClient classes and `jfoundry-restclient-spring` are present; the customizer applies the configured logging level to Boot-managed builders. |

## Notes

- Kafka sender auto-configuration runs after Spring Boot's `KafkaAutoConfiguration`, so a
  Boot-created `KafkaOperations` bean is visible before jfoundry evaluates the sender condition.
- jfoundry registers no fallback `MessageSender`. Add a broker-specific starter or define an
  application `MessageSender` before enabling Outbox delivery.
- `TransactionRunnerAutoConfiguration` runs after Spring Boot transaction auto-configuration so
  JDBC, JPA, or JTA transaction managers are visible before its bean conditions are evaluated.
- Transaction support is explicit. Inbox and Outbox starters include the transaction starter because
  their templates and dispatchers require a `TransactionRunner`; the baseline starter does not.
- Domain-event, distributed-lock, and observability starters use Spring Boot's standard AOP
  auto-configuration through `spring-boot-starter-aspectj`. Proxy strategy and AOP opt-out therefore
  follow Spring Boot's `spring.aop.*` properties; jfoundry does not register its own proxy creator.
- The messaging starter uses Spring Boot's `spring-boot-starter-json`, which provides Jackson 3 as
  Spring Boot 4's default JSON mapper. The shipped JFoundry serializer and jMolecules integration use
  `tools.jackson.databind.ObjectMapper`; the Outbox starter inherits this capability through messaging.
  JFoundry does not support Spring Boot's Jackson 2 compatibility module.
- Distributed lock support is explicit. The default Spring Boot starter does not pull Redisson.
- Inbound and outbound HTTP logging are independent. Both emit categorized events at `INFO`, remove URI queries,
  redact credentials, cookies, tokens, secrets, and API keys, and cap `FULL` JSON body capture at the configured
  `jfoundry.web.mvc.logging.max-body-bytes` or `jfoundry.web.rest-client.logging.max-body-bytes` limit, 8 KiB by
  default and at most 65536; values outside 1 through 65536 fail startup.
  Client duration ends at response headers; Servlet duration ends at synchronous or async terminal
  completion. Neither is an end-to-end client latency measurement or a business audit event.
- For a Spring Boot Native Image, `jfoundry.outbox.dispatcher.enabled` is evaluated at AOT time.
  Building with `false` cannot start a worker later by flipping the property on the native
  executable.
- `OutboxDispatcher` is the dispatch service port. `JdkOutboxWorker` is the process-local timer
  that invokes dispatch, recovery, and cleanup. Applications should not call `OutboxDispatcher`
  on a schedule of their own.
