package io.huahill.jfoundry.infrastructure.jdbc;

/// SQL features shared by the framework stores. H2 is used for local tests.
public enum JdbcDialect {
    MYSQL, POSTGRESQL, H2;

    public static JdbcDialect forProduct(String product) {
        return switch (product) {
            case "MySQL" -> MYSQL;
            case "PostgreSQL" -> POSTGRESQL;
            case "H2" -> H2;
            default -> throw new IllegalArgumentException("Unsupported JDBC database product: " + product);
        };
    }

    public String limit() { return " LIMIT ?"; }

    public String forUpdate() { return " FOR UPDATE"; }
}
