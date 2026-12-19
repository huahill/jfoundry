package io.huahill.jfoundry.integration.nativeimage.jpa;

import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class NativeJpaOutboxIT {
    private static final Path APPLICATION = Path.of("target/jfoundry-spring-jpa-native").toAbsolutePath();
    private static final Path LOG = Path.of("target/native-jpa.log");

    @Container
    static final PostgreSQLContainer postgresql = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void nativeConsumerMigratesAndRecordsApplicationServiceEventsAtomically() throws Exception {
        assertThat(Files.isExecutable(APPLICATION)).as("JPA Native Image executable").isTrue();
        int port;
        try (var socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        Process application = new ProcessBuilder(APPLICATION.toString(),
                "--spring.profiles.active=native-jpa",
                "--server.port=" + port,
                "--verify.workflow",
                "--spring.datasource.url=" + postgresql.getJdbcUrl(),
                "--spring.datasource.username=" + postgresql.getUsername(),
                "--spring.datasource.password=" + postgresql.getPassword())
                .redirectErrorStream(true).redirectOutput(LOG.toFile()).start();
        try (var consumer = new NativeConsumer(application)) {
            awaitReady(consumer.process(), port);
            NativeJpaOutboxAssertions.verify(port, postgresql.getJdbcUrl(),
                    postgresql.getUsername(), postgresql.getPassword());
            try (var db = java.sql.DriverManager.getConnection(postgresql.getJdbcUrl(),
                    postgresql.getUsername(), postgresql.getPassword());
                 var statement = db.createStatement();
                 var rows = statement.executeQuery("select workflow_status, context_json from jfoundry_workflow")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("SUCCEEDED");
                assertThat(rows.getString(2)).contains("tenant", "42");
                assertThat(rows.next()).isFalse();
            }
        }
    }

    private record NativeConsumer(Process process) implements AutoCloseable {
        @Override
        public void close() throws InterruptedException {
            process.destroy();
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
            }
        }
    }

    private static void awaitReady(Process application, int port) throws Exception {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
        var request = HttpRequest.newBuilder(URI.create(
                "http://127.0.0.1:" + port + "/jfoundry/native/jpa/ready"))
                .timeout(Duration.ofSeconds(2)).GET().build();
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (System.nanoTime() < deadline) {
            assertThat(application.isAlive()).as("Native JPA consumer must remain alive").isTrue();
            try {
                var response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200 && response.body().equals("https")) {
                    return;
                }
            } catch (java.io.IOException notReady) {
                // The process may not have opened its HTTP listener yet.
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Native JPA consumer did not become ready within 60 seconds.");
    }
}
