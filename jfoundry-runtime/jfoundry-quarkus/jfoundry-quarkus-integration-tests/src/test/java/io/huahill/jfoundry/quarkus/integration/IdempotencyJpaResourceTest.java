package io.huahill.jfoundry.quarkus.integration;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static io.restassured.RestAssured.given;
import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

@QuarkusTest
class IdempotencyJpaResourceTest {

    @Test
    void modeACommitsReplaysAndRollsBackAtomicallyWithJpaTransaction() {
        when()
                .get("/jfoundry/idempotency/local-commit-and-replay")
                .then()
                .statusCode(200)
                .body(equalTo("true,1,true"));

        when()
                .get("/jfoundry/idempotency/local-rollback")
                .then()
                .statusCode(200)
                .body(equalTo("true,true"));
    }

    @Test
    void mapsIdempotencyConflictAndInProgressToHttp409ProblemDetails() {
        given()
                .header("Accept-Language", "en")
                .when()
                .get("/jfoundry/idempotency/local-conflict")
                .then()
                .statusCode(409)
                .contentType("application/problem+json")
                .body("type", equalTo("urn:jfoundry:problem:idempotency-conflict"))
                .body("code", equalTo("idempotency.key-conflict"))
                .body("replayable", equalTo(false));

        given()
                .header("Accept-Language", "en")
                .when()
                .get("/jfoundry/idempotency/in-progress")
                .then()
                .statusCode(409)
                .contentType("application/problem+json")
                .body("type", equalTo("urn:jfoundry:problem:idempotency-in-progress"))
                .body("code", equalTo("idempotency.in-progress"))
                .body("inProgress", equalTo(true))
                .body("replayable", equalTo(false));
    }

    @Test
    void modeBRunsOutsideTransactionReturnsOutcomeUnknown409AndSupportsReconciliation() {
        String key = "q-reconcile-" + UUID.randomUUID();

        given()
                .header("Accept-Language", "zh-CN")
                .queryParam("key", key)
                .when()
                .get("/jfoundry/idempotency/remote-unknown")
                .then()
                .statusCode(409)
                .contentType("application/problem+json")
                .body("type", equalTo("urn:jfoundry:problem:idempotency-outcome-unknown"))
                .body("title", equalTo("幂等执行结果未确认"))
                .body("detail", containsString("禁止自动重放"))
                .body("code", equalTo("idempotency.outcome-unknown"))
                .body("replayable", equalTo(false))
                .body("reconciliationRequired", equalTo(true));

        given()
                .queryParam("key", key)
                .when()
                .get("/jfoundry/idempotency/remote-reconcile")
                .then()
                .statusCode(200)
                .body(equalTo(key + ":RECONCILED"));
    }
}
