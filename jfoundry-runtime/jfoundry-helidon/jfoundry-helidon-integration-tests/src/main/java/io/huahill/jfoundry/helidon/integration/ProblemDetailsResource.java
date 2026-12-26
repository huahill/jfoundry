package io.huahill.jfoundry.helidon.integration;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import io.huahill.jfoundry.application.exception.InvalidArgumentException;
import io.huahill.jfoundry.application.idempotency.IdempotencyConflictException;
import io.huahill.jfoundry.application.idempotency.IdempotencyInProgressException;
import io.huahill.jfoundry.application.idempotency.IdempotencyKey;
import io.huahill.jfoundry.application.idempotency.IdempotencyOutcomeUnknownException;
import io.huahill.jfoundry.application.idempotency.IdempotencyScope;

import java.time.Instant;
import java.util.List;

/// Consumer endpoint for the shared JFoundry problem response contract.
@Path("/jfoundry/problems")
@ApplicationScoped
public class ProblemDetailsResource {

    @GET
    public String invalidArgument() {
        throw new InvalidArgumentException("order id is required");
    }

    @GET
    @Path("/idempotency-conflict")
    public String idempotencyConflict() {
        throw new IdempotencyConflictException(IdempotencyScope.of("ci.env.update"), IdempotencyKey.of("k-1"));
    }

    @GET
    @Path("/idempotency-in-progress")
    public String idempotencyInProgress() {
        throw new IdempotencyInProgressException(
                IdempotencyScope.of("ci.release.push"), IdempotencyKey.of("k-2"), Instant.parse("2026-12-26T00:01:00Z"));
    }

    @GET
    @Path("/idempotency-outcome-unknown")
    public String idempotencyOutcomeUnknown() {
        throw new IdempotencyOutcomeUnknownException(
                IdempotencyScope.of("ci.release.push"), IdempotencyKey.of("k-3"), "HTTP_504", "Gateway timeout");
    }

    @POST
    @Path("/deployments")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response createDeployment(@Valid DeploymentRequest request) {
        return Response.noContent().build();
    }

    @GET
    @Path("/validation/query")
    public Response validateQuery(
            @QueryParam("value") @Size(min = 3, message = "must have at least 3 characters") String value) {
        return Response.noContent().build();
    }

    @GET
    @Path("/validation/path/{value}")
    public Response validatePath(
            @PathParam("value") @Size(min = 3, message = "must have at least 3 characters") String value) {
        return Response.noContent().build();
    }

    @GET
    @Path("/validation/header")
    public Response validateHeader(
            @HeaderParam("X-Value") @Size(min = 3, message = "must have at least 3 characters") String value) {
        return Response.noContent().build();
    }

    public static final class DeploymentRequest {

        @NotEmpty(message = "must not be empty")
        private List<String> services;

        public List<String> getServices() {
            return services;
        }

        public void setServices(List<String> services) {
            this.services = services;
        }
    }
}
