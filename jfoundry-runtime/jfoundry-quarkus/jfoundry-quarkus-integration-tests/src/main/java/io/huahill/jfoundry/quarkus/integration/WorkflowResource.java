package io.huahill.jfoundry.quarkus.integration;

import io.huahill.jfoundry.application.workflow.*;
import io.huahill.jfoundry.domain.workflow.ContextKey;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;

@Path("/jfoundry/workflow")
@ApplicationScoped
public class WorkflowResource {
    @Inject WorkflowEngine engine;

    @Produces
    @Singleton
    static Handlers registry() {
        var handlers = new Handlers();
        handlers.register("record", ctx -> TaskResult.success().output(ContextKey.longKey("tenant"), 42L));
        return handlers;
    }

    @GET
    @jakarta.ws.rs.Produces("text/plain")
    public String roundTrip() {
        var id = engine.submit(new WorkflowDefinition("probe", sequence("root", task("app","record")), 1));
        try (var runtime = new WorkflowRuntime(engine,"test",1,Runnable::run, error -> { throw error; })) {
            runtime.dispatch();
        }
        var workflow = engine.find(id).orElseThrow().workflow();
        return workflow.status() + ":" + workflow.context().require(ContextKey.longKey("tenant"));
    }
}
