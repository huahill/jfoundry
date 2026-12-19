package io.huahill.jfoundry.quarkus.integration;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;



@Tag("middleware-integration")
@QuarkusTest
@QuarkusTestResource(value = PostgreSqlTestResource.class, restrictToAnnotatedClass = true)
class PostgreSqlWorkflowTest {
    @Test
    void workflowRoundTripUsesTheJpaTransaction() {
        io.restassured.RestAssured.given().when().get("/jfoundry/workflow").then()
                .statusCode(200).body(org.hamcrest.Matchers.equalTo("SUCCEEDED:42"));
    }
}
