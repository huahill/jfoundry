package io.huahill.jfoundry.helidon.integration;

import io.helidon.microprofile.testing.Socket;
import io.helidon.microprofile.testing.junit5.HelidonTest;
import jakarta.inject.Inject;
import jakarta.json.JsonObject;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

@HelidonTest
class ProblemDetailsResourceTest {

    @Inject
    @Socket("@default")
    WebTarget target;

    @Test
    void doesNotConstrainTheExceptionResponseMediaType() throws NoSuchMethodException {
        Produces produces = ProblemDetailsResource.class.getMethod("invalidArgument").getAnnotation(Produces.class);

        assertNull(produces);
    }

    @Test
    void rendersRequestValidationAsTheSharedProblem() {
        try (Response response = target.path("/jfoundry/problems/deployments")
                .request()
                .post(Entity.json("{}"))) {
            assertEquals(400, response.getStatus());
            assertEquals("application/problem+json", response.getMediaType().toString());
            JsonObject problem = response.readEntity(JsonObject.class);
            assertEquals("urn:jfoundry:problem:request-validation", problem.getString("type"));
            assertEquals("Request validation failed", problem.getString("title"));
            assertEquals(400, problem.getInt("status"));
            assertEquals("The request failed validation. See 'errors' for details.",
                    problem.getString("detail"));
            JsonObject error = problem.getJsonArray("errors").getJsonObject(0);
            assertEquals("#/services", error.getString("pointer"));
            assertEquals("must not be empty", error.getString("detail"));
            assertFalse(error.containsKey("rejectedValue"));
            assertFalse(problem.containsKey("code"));
        }
    }

    @Test
    void rendersNonDocumentRequestValidationWithoutPointers() {
        assertDetailOnlyValidation(target.path("/jfoundry/problems/validation/query")
                .queryParam("value", "x")
                .request()
                .get());
        assertDetailOnlyValidation(target.path("/jfoundry/problems/validation/path/x")
                .request()
                .get());
        assertDetailOnlyValidation(target.path("/jfoundry/problems/validation/header")
                .request()
                .header("X-Value", "x")
                .get());
    }

    @Test
    void rendersIdempotencyExceptionsAsExplicitConflictProblems() {
        try (Response response = target.path("/jfoundry/problems/idempotency-conflict")
                .request()
                .header("Accept-Language", "en")
                .get()) {
            assertEquals(409, response.getStatus());
            assertEquals("application/problem+json", response.getMediaType().toString());
            JsonObject problem = response.readEntity(JsonObject.class);
            assertEquals("urn:jfoundry:problem:idempotency-conflict", problem.getString("type"));
            assertEquals("idempotency.key-conflict", problem.getString("code"));
            assertFalse(problem.getBoolean("replayable"));
        }

        try (Response response = target.path("/jfoundry/problems/idempotency-in-progress")
                .request()
                .header("Accept-Language", "en")
                .get()) {
            assertEquals(409, response.getStatus());
            JsonObject problem = response.readEntity(JsonObject.class);
            assertEquals("urn:jfoundry:problem:idempotency-in-progress", problem.getString("type"));
            assertEquals("idempotency.in-progress", problem.getString("code"));
            assertEquals(true, problem.getBoolean("inProgress"));
            assertFalse(problem.getBoolean("replayable"));
        }

        try (Response response = target.path("/jfoundry/problems/idempotency-outcome-unknown")
                .request()
                .header("Accept-Language", "zh-CN")
                .get()) {
            assertEquals(409, response.getStatus());
            JsonObject problem = response.readEntity(JsonObject.class);
            assertEquals("urn:jfoundry:problem:idempotency-outcome-unknown", problem.getString("type"));
            assertEquals("幂等执行结果未确认", problem.getString("title"));
            assertEquals("idempotency.outcome-unknown", problem.getString("code"));
            assertFalse(problem.getBoolean("replayable"));
            assertEquals(true, problem.getBoolean("reconciliationRequired"));
        }
    }

    private static void assertDetailOnlyValidation(Response response) {
        try (response) {
            assertEquals(400, response.getStatus());
            assertEquals("application/problem+json", response.getMediaType().toString());
            JsonObject problem = response.readEntity(JsonObject.class);
            assertEquals("urn:jfoundry:problem:request-validation", problem.getString("type"));
            JsonObject error = problem.getJsonArray("errors").getJsonObject(0);
            assertEquals("must have at least 3 characters", error.getString("detail"));
            assertFalse(error.containsKey("pointer"));
        }
    }
}
