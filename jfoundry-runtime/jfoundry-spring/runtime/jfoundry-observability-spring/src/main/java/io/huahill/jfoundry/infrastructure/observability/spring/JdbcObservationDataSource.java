package io.huahill.jfoundry.infrastructure.observability.spring;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Lightweight {@link DataSource} decorator emitting Micrometer {@link Observation}
/// signals for raw JDBC statement executions using standard JDK dynamic proxies.
///
/// It records only bounded database attributes ({@code db.system}, {@code db.operation},
/// {@code db.sql.table}, and {@code jfoundry.outcome}) plus an optional batch statement count
/// ({@code db.batch.size}) on batch executions. Raw SQL literals, bind values, business
/// identifiers, and exception text are never attached.
///
/// When an outer database observation (such as a MyBatis interceptor) is already active on
/// the current thread, this decorator skips emitting a duplicate nested JDBC observation.
public final class JdbcObservationDataSource implements DataSource {

    public static final String OBSERVATION_NAME = "jfoundry.jdbc.execute";

    private static final String DB_SYSTEM_TAG = "db.system";
    private static final String DB_OPERATION_TAG = "db.operation";
    private static final String DB_SQL_TABLE_TAG = "db.sql.table";
    private static final String DB_BATCH_SIZE_TAG = "db.batch.size";
    private static final String OUTCOME_TAG = "jfoundry.outcome";
    private static final String SUCCESS = "success";
    private static final String ERROR = "error";
    private static final int MAX_TABLE_LENGTH = 64;

    private static final Pattern TABLE_PATTERN = Pattern.compile(
            "(?i)\\b(?:from|into|update|join)\\s+[`\"]?([A-Za-z0-9_.$]+)[`\"]?");

    private final DataSource target;
    private final Supplier<ObservationRegistry> registrySupplier;
    private volatile String cachedDbSystem;

    public JdbcObservationDataSource(DataSource target, ObservationRegistry registry) {
        this(target, () -> Objects.requireNonNull(registry, "registry must not be null"));
    }

    public JdbcObservationDataSource(DataSource target, Supplier<ObservationRegistry> registrySupplier) {
        this.target = Objects.requireNonNull(target, "target must not be null");
        this.registrySupplier = Objects.requireNonNull(registrySupplier, "registrySupplier must not be null");
    }

    /// Returns the wrapped target {@link DataSource}.
    public DataSource target() {
        return target;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return wrapConnection(target.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return wrapConnection(target.getConnection(username, password));
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return target.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        target.setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        target.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return target.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return target.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return iface.cast(this);
        }
        if (iface.isInstance(target)) {
            return iface.cast(target);
        }
        return target.unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return iface.isInstance(this) || iface.isInstance(target) || target.isWrapperFor(iface);
    }

    private Connection wrapConnection(Connection delegate) {
        if (delegate == null) {
            return null;
        }
        String dbSystem = resolveDbSystem(delegate);
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                new ConnectionHandler(delegate, registrySupplier, dbSystem));
    }

    private String resolveDbSystem(Connection connection) {
        String existing = cachedDbSystem;
        if (existing != null) {
            return existing;
        }
        String detected = detectDbSystem(connection);
        cachedDbSystem = detected;
        return detected;
    }

    static String detectDbSystem(Connection connection) {
        try {
            DatabaseMetaData metaData = connection.getMetaData();
            if (metaData == null) {
                return "sql";
            }
            return normalizeDbSystem(metaData.getDatabaseProductName());
        } catch (SQLException | RuntimeException ignored) {
            return "sql";
        }
    }

    static String normalizeDbSystem(String productName) {
        if (productName == null || productName.isBlank()) {
            return "sql";
        }
        String lower = productName.toLowerCase(Locale.ROOT);
        if (lower.contains("mariadb")) {
            return "mariadb";
        }
        if (lower.contains("mysql")) {
            return "mysql";
        }
        if (lower.contains("postgres")) {
            return "postgresql";
        }
        if (lower.contains("h2")) {
            return "h2";
        }
        if (lower.contains("oracle")) {
            return "oracle";
        }
        if (lower.contains("sql server") || lower.contains("mssql")) {
            return "mssql";
        }
        if (lower.contains("sqlite")) {
            return "sqlite";
        }
        return "sql";
    }

    static SqlSummary summarize(String sql, boolean batch) {
        if (sql == null || sql.isBlank()) {
            String op = batch ? "BATCH" : "SQL";
            return new SqlSummary(op, "unknown", "JDBC " + op);
        }
        String verb = extractLeadingVerb(sql);
        Matcher tableMatcher = TABLE_PATTERN.matcher(sql);
        String table = "unknown";
        if (tableMatcher.find()) {
            String candidate = tableMatcher.group(1);
            if (candidate.length() <= MAX_TABLE_LENGTH) {
                table = candidate;
            }
        }
        String op = batch ? "BATCH_" + verb : verb;
        String name = batch ? ("JDBC BATCH " + verb + " " + table) : ("JDBC " + verb + " " + table);
        return new SqlSummary(op, table, name);
    }

    private static String extractLeadingVerb(String sql) {
        int length = sql.length();
        int i = 0;
        while (i < length) {
            char c = sql.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '/' && i + 1 < length && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                if (end < 0) {
                    return "SQL";
                }
                i = end + 2;
            } else if (c == '-' && i + 1 < length && sql.charAt(i + 1) == '-') {
                int end = sql.indexOf('\n', i + 2);
                if (end < 0) {
                    return "SQL";
                }
                i = end + 1;
            } else {
                break;
            }
        }
        int start = i;
        while (i < length && isAsciiLetter(sql.charAt(i))) {
            i++;
        }
        return i > start ? sql.substring(start, i).toUpperCase(Locale.ROOT) : "SQL";
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    record SqlSummary(String operation, String table, String contextualName) {}

    private static final class ConnectionHandler implements InvocationHandler {

        private final Connection delegate;
        private final Supplier<ObservationRegistry> registrySupplier;
        private final String dbSystem;

        private ConnectionHandler(Connection delegate,
                                  Supplier<ObservationRegistry> registrySupplier,
                                  String dbSystem) {
            this.delegate = delegate;
            this.registrySupplier = registrySupplier;
            this.dbSystem = dbSystem;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if ("equals".equals(name) && args != null && args.length == 1) {
                return proxy == args[0];
            }
            if ("hashCode".equals(name)) {
                return System.identityHashCode(proxy);
            }
            if ("unwrap".equals(name) && args != null && args.length == 1 && args[0] instanceof Class<?> type) {
                if (type.isInstance(proxy)) {
                    return proxy;
                }
                if (type.isInstance(delegate)) {
                    return delegate;
                }
                return delegate.unwrap(type);
            }
            if ("isWrapperFor".equals(name) && args != null && args.length == 1 && args[0] instanceof Class<?> type) {
                return type.isInstance(proxy) || type.isInstance(delegate) || delegate.isWrapperFor(type);
            }
            Object result = invokeTarget(delegate, method, args);
            if (result instanceof CallableStatement callable) {
                String sql = args != null && args.length > 0 && args[0] instanceof String s ? s : null;
                return wrapStatement(CallableStatement.class, callable, sql, registrySupplier, dbSystem);
            }
            if (result instanceof PreparedStatement prepared) {
                String sql = args != null && args.length > 0 && args[0] instanceof String s ? s : null;
                return wrapStatement(PreparedStatement.class, prepared, sql, registrySupplier, dbSystem);
            }
            if (result instanceof Statement statement) {
                return wrapStatement(Statement.class, statement, null, registrySupplier, dbSystem);
            }
            return result;
        }
    }

    private static Statement wrapStatement(Class<? extends Statement> iface,
                                           Statement delegate,
                                           String preparedSql,
                                           Supplier<ObservationRegistry> registrySupplier,
                                           String dbSystem) {
        return (Statement) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[] {iface},
                new StatementHandler(delegate, preparedSql, registrySupplier, dbSystem));
    }

    private static final class StatementHandler implements InvocationHandler {

        private final Statement delegate;
        private final String preparedSql;
        private final Supplier<ObservationRegistry> registrySupplier;
        private final String dbSystem;
        private int batchSize;

        private StatementHandler(Statement delegate,
                                 String preparedSql,
                                 Supplier<ObservationRegistry> registrySupplier,
                                 String dbSystem) {
            this.delegate = delegate;
            this.preparedSql = preparedSql;
            this.registrySupplier = registrySupplier;
            this.dbSystem = dbSystem;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if ("equals".equals(name) && args != null && args.length == 1) {
                return proxy == args[0];
            }
            if ("hashCode".equals(name)) {
                return System.identityHashCode(proxy);
            }
            if ("unwrap".equals(name) && args != null && args.length == 1 && args[0] instanceof Class<?> type) {
                if (type.isInstance(proxy)) {
                    return proxy;
                }
                if (type.isInstance(delegate)) {
                    return delegate;
                }
                return delegate.unwrap(type);
            }
            if ("isWrapperFor".equals(name) && args != null && args.length == 1 && args[0] instanceof Class<?> type) {
                return type.isInstance(proxy) || type.isInstance(delegate) || delegate.isWrapperFor(type);
            }
            if ("addBatch".equals(name)) {
                batchSize++;
                return invokeTarget(delegate, method, args);
            }
            if ("clearBatch".equals(name)) {
                batchSize = 0;
                return invokeTarget(delegate, method, args);
            }
            if (!isExecutionMethod(name)) {
                return invokeTarget(delegate, method, args);
            }
            boolean isBatch = "executeBatch".equals(name) || "executeLargeBatch".equals(name);
            int currentBatch = isBatch ? batchSize : 0;
            if (isBatch) {
                batchSize = 0;
            }
            ObservationRegistry registry = registrySupplier.get();
            if (registry == null || registry == ObservationRegistry.NOOP || insideDatabaseObservation(registry)) {
                return invokeTarget(delegate, method, args);
            }
            String sql = preparedSql;
            if (sql == null && args != null && args.length > 0 && args[0] instanceof String s) {
                sql = s;
            }
            SqlSummary summary = summarize(sql, isBatch);
            Observation observation = Observation.createNotStarted(OBSERVATION_NAME, registry)
                    .contextualName(summary.contextualName())
                    .lowCardinalityKeyValue(DB_SYSTEM_TAG, dbSystem)
                    .lowCardinalityKeyValue(DB_OPERATION_TAG, summary.operation())
                    .lowCardinalityKeyValue(DB_SQL_TABLE_TAG, summary.table());
            if (isBatch && currentBatch > 0) {
                observation.highCardinalityKeyValue(DB_BATCH_SIZE_TAG, String.valueOf(currentBatch));
            }
            observation.start();
            try (Observation.Scope ignored = observation.openScope()) {
                Object result = invokeTarget(delegate, method, args);
                observation.lowCardinalityKeyValue(OUTCOME_TAG, SUCCESS);
                return result;
            } catch (Throwable error) {
                observation.lowCardinalityKeyValue(OUTCOME_TAG, ERROR);
                throw error;
            } finally {
                observation.stop();
            }
        }

        private static boolean isExecutionMethod(String methodName) {
            return "execute".equals(methodName)
                    || "executeQuery".equals(methodName)
                    || "executeUpdate".equals(methodName)
                    || "executeLargeUpdate".equals(methodName)
                    || "executeBatch".equals(methodName)
                    || "executeLargeBatch".equals(methodName);
        }

        private static boolean insideDatabaseObservation(ObservationRegistry registry) {
            Observation current = registry.getCurrentObservation();
            if (current == null) {
                return false;
            }
            Observation.Context context = current.getContext();
            String currentName = context.getName();
            if (currentName != null && (OBSERVATION_NAME.equals(currentName) || currentName.startsWith("db."))) {
                return true;
            }
            return context.getLowCardinalityKeyValue(DB_SYSTEM_TAG) != null;
        }
    }

    private static Object invokeTarget(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getTargetException();
        }
    }
}
