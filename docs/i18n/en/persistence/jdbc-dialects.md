# JDBC dialects and contract tests

Workflow, Inbox and Outbox borrow the caller's transaction connection through `JdbcConnectionAccess`.
The default resolver matches its metadata on each operation. It caches registrations, so a routing data
source can serve different products across transactions. Route before acquiring a transaction connection.
Switching products inside a transaction does not give cross-database atomicity.

## Register a dialect

MySQL (`mysql`) and PostgreSQL (`postgresql`) are supported in production. H2 (`h2`) is for local tests.
Use the application's existing driver and migrations. No extra dialect dependency is required.

For another product, implement a thread-safe `JdbcDialect` with a stable unique id. Match product and
version in `supports`. Return a `JdbcQuery` containing ordered SQL and its positional parameters from
`limit`. Render a single-table locked read in `selectForUpdate`, preserving predicate bindings. Use
only trusted SQL fragments. Bind external values as parameters.

Register the implementation's fully qualified class name in the following service file in your adapter JAR.

```text
META-INF/services/io.huahill.jfoundry.infrastructure.jdbc.JdbcDialect
```

The default registry discovers services visible to the SPI class loader. No match, duplicate ids or
multiple matches fail explicitly. For custom class loaders or native images, you can bypass discovery
and supply the entire set of dialects to the store's connection access.

```java
var access = hostAccess.withDialects(new JdbcDialectResolver(new VendorDialect()));
var workflow = new JdbcWorkflowStore(access, "jfoundry_");
```

## Add Inbox only when needed

Register an `InboxInsertStrategy` with the same id in the file below, or construct
`new JdbcInboxMessageStore(access, new VendorInboxInsert())`. The explicit constructor uses only
the strategies provided. Workflow and Outbox do not load Inbox services.

```text
META-INF/services/io.huahill.jfoundry.infrastructure.inbox.jdbc.InboxInsertStrategy
```

Insert a PROCESSING row and preserve the entire existing row on a duplicate consumer and message pair.
Use the supplied id and token, and bind timestamps for claim, creation and update.
Propagate unrelated errors. The store verifies ownership under lock, including when the driver reports
a duplicate as one affected row. Lease expiry, retries and claim tokens remain in the store.

## Test a database

Use `io.github.huahill:jfoundry-jdbc-tck` in Maven test scope. Supply a driver and **an isolated empty
test database** with the standard framework tables, plus `CREATE TABLE jfoundry_tck_probe (id INTEGER PRIMARY KEY)`.
Use your own schema migration for a new product. The suite commits rows, runs competing transactions
and assumes independent connections. Discard the database after each run.

```java
JdbcFixture fixture = testDataSource::getConnection;
fixture.verifyAll("vendor");
```

Import `io.huahill.jfoundry.testing.jdbc.JdbcFixture`. For explicit registration, override
`access(Connection)` and optionally `inbox(Connection)`. Individual contracts such as
`WorkflowStoreContract.verify(fixture)` can run separately. The full suite checks limits, lock release,
transaction rollback, version conflicts, competing claims, stale tokens and cleanup. Validate migrations,
driver behavior and native registration on your real target in addition to the suite.

For a routing data source, also run the following check with two independently provisioned products.

```java
JdbcDialectContract.verifyRouting(JdbcDialectResolver.defaults(),
        mysql::getConnection, "mysql", postgres::getConnection, "postgresql");
```

## Migration

`JdbcDialect` changed from an enum to an SPI. Recompile direct users. Replace `forProduct` and enum
switches with `JdbcDialectResolver.defaults().resolve(metadata)` or use `JdbcStatements.dialect()`.
Replace SQL suffix concatenation with `queryLimited` and `selectForUpdate`. Existing store constructors,
runtime starters and application tables are unchanged.
