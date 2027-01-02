package io.huahill.jfoundry.integration.nativeimage.jpa;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

final class NativeJpaOutboxAssertions {
    private NativeJpaOutboxAssertions() {
    }

    static void verify(int port, String jdbcUrl, String username, String password) throws Exception {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        String base = "http://127.0.0.1:" + port + "/jfoundry/native/jpa";
        var ready = http.send(HttpRequest.newBuilder(URI.create(base + "/ready"))
                .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(ready.statusCode()).isEqualTo(200);
        assertThat(ready.body()).isEqualTo("https");

        var committed = http.send(HttpRequest.newBuilder(URI.create(base + "/orders/committed-order"))
                .timeout(Duration.ofSeconds(10)).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(committed.statusCode()).as(committed.body()).isEqualTo(200);
        assertThat(committed.body()).isEqualTo("committed");

        var rejected = http.send(HttpRequest.newBuilder(URI.create(base + "/rejected-orders/rejected-order"))
                .timeout(Duration.ofSeconds(10)).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(409);
        assertThat(rejected.body()).isEqualTo("rolled-back");

        try (var connection = DriverManager.getConnection(jdbcUrl, username, password);
             var statement = connection.createStatement()) {
            try (var rows = statement.executeQuery("select id from native_order")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("committed-order");
                assertThat(rows.next()).isFalse();
            }
            try (var rows = statement.executeQuery("""
                    select topic, payload_key, payload_type, payload_json, status,
                           aggregate_type, aggregate_id, aggregate_version
                    from jfoundry_outbox_message
                    """)) {
                assertThat(rows.next()).as("Application-service event must reach the JPA Outbox").isTrue();
                assertThat(rows.getString("topic")).isEqualTo("native.orders");
                assertThat(rows.getString("payload_key")).isEqualTo("committed-order");
                assertThat(rows.getString("payload_type")).isEqualTo("native.order.created.v1");
                assertThat(rows.getString("payload_json")).contains("\"orderId\":\"committed-order\"");
                assertThat(rows.getString("status")).isEqualTo("PENDING");
                assertThat(rows.getString("aggregate_type")).isEqualTo("NativeOrder");
                assertThat(rows.getString("aggregate_id")).isEqualTo("committed-order");
                assertThat(rows.getLong("aggregate_version")).isEqualTo(1L);
                assertThat(rows.next()).as("Rejected events must not leave Outbox rows").isFalse();
            }
            try (var rows = statement.executeQuery(
                    "select count(*) from flyway_schema_history where success = true and version = '1'")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt(1)).isEqualTo(1);
            }
        }
    }
}
