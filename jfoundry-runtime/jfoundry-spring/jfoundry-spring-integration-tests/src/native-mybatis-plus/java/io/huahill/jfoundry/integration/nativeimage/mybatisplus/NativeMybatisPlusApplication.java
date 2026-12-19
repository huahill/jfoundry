package io.huahill.jfoundry.integration.nativeimage.mybatisplus;

import io.huahill.jfoundry.application.workflow.*;
import io.huahill.jfoundry.domain.workflow.ContextKey;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import io.huahill.jfoundry.domain.workflow.WorkflowStatus;
import org.springframework.boot.ApplicationRunner;
import io.huahill.jfoundry.infrastructure.persistence.AuditActorProvider;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.util.Optional;

/// Native Image consumer used to certify the JFoundry MyBatis-Plus Spring Boot starter.
@SpringBootApplication
@MapperScan(basePackageClasses = NativeAuditRecordMapper.class, sqlSessionFactoryRef = "sqlSessionFactory")
public class NativeMybatisPlusApplication {

    public static void main(String[] args) {
        SpringApplication.run(NativeMybatisPlusApplication.class, args);
    }

    @Bean
    AuditActorProvider nativeAuditActorProvider() {
        return () -> Optional.of("native-test");
    }

    @Bean
    Handlers workflowHandlers() {
        var handlers = new Handlers();
        handlers.register("record", context -> TaskResult.success().output(ContextKey.longKey("tenant"), 42L));
        return handlers;
    }

    @Bean
    ApplicationRunner verifyWorkflow(WorkflowEngine engine) {
        return arguments -> {
            if (!arguments.containsOption("verify.workflow")) return;
            var id = engine.submit(new WorkflowDefinition("native",
                    WorkflowDefinition.sequence("root", WorkflowDefinition.task("one", "record")), 1));
            try (var runtime = new WorkflowRuntime(engine, "native", 1, Runnable::run, error -> { throw error; })) {
                runtime.dispatch();
            }
            var result = engine.find(id).orElseThrow().workflow();
            if (result.status() != WorkflowStatus.SUCCEEDED
                    || result.context().require(ContextKey.longKey("tenant")) != 42L) {
                throw new IllegalStateException("Native workflow could not reload persisted output");
            }
        };
    }
}
