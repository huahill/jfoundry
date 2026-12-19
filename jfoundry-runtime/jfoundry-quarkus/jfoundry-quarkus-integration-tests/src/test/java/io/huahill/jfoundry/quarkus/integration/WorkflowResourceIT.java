package io.huahill.jfoundry.quarkus.integration;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;


@QuarkusIntegrationTest
@TestProfile(PostgreSqlIntegrationTestProfile.class)
class WorkflowResourceIT {
    @Test
    void workflowRoundTripUsesTheJpaTransaction() {
        io.restassured.RestAssured.given().when().get("/jfoundry/workflow").then()
                .statusCode(200).body(org.hamcrest.Matchers.equalTo("SUCCEEDED:42"));
    }
}
