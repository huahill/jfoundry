package io.huahill.jfoundry.autoconfigure.idempotency;

import io.huahill.jfoundry.application.idempotency.IdempotencyConflictException;
import io.huahill.jfoundry.application.idempotency.IdempotencyInProgressException;
import io.huahill.jfoundry.application.idempotency.IdempotencyKey;
import io.huahill.jfoundry.application.idempotency.IdempotencyOutcomeUnknownException;
import io.huahill.jfoundry.application.idempotency.IdempotencyScope;
import io.huahill.jfoundry.autoconfigure.webmvc.WebMvcProblemDetailAutoConfiguration;
import io.huahill.jfoundry.webmvc.spring.ProblemDetailsExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.i18n.LocaleContextHolder;

import java.time.Instant;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyProblemDetailsTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    IdempotencyWebAutoConfiguration.class,
                    WebMvcProblemDetailAutoConfiguration.class));

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void mapsAllThreeIdempotencyExceptionsToExplicitProblemDetailsThroughWebMvcHandler() {
        runner.run(context -> {
            assertThat(context)
                    .hasSingleBean(IdempotencyProblemMapper.class)
                    .hasSingleBean(ProblemDetailsExceptionHandler.class);
            var handler = context.getBean(ProblemDetailsExceptionHandler.class);

            LocaleContextHolder.setLocale(Locale.ENGLISH);
            var conflictResponse = handler.handleConflict(
                    new IdempotencyConflictException(IdempotencyScope.of("ci.env.update"), IdempotencyKey.of("k-1")));
            assertThat(conflictResponse.getStatusCode().value()).isEqualTo(409);
            assertThat(conflictResponse.getBody()).isNotNull();
            assertThat(conflictResponse.getBody().getType()).isEqualTo(IdempotencyProblemMapper.TYPE_CONFLICT);
            assertThat(conflictResponse.getBody().getTitle()).isEqualTo("Idempotency conflict");
            assertThat(conflictResponse.getBody().getProperties())
                    .containsEntry("code", IdempotencyConflictException.PROBLEM_CODE)
                    .containsEntry("replayable", false);

            var inProgressResponse = handler.handleConflict(
                    new IdempotencyInProgressException(IdempotencyScope.of("ci.release.push"), IdempotencyKey.of("k-2"),
                            Instant.parse("2026-12-26T00:01:00Z")));
            assertThat(inProgressResponse.getStatusCode().value()).isEqualTo(409);
            assertThat(inProgressResponse.getBody()).isNotNull();
            assertThat(inProgressResponse.getBody().getType()).isEqualTo(IdempotencyProblemMapper.TYPE_IN_PROGRESS);
            assertThat(inProgressResponse.getBody().getProperties())
                    .containsEntry("code", IdempotencyInProgressException.PROBLEM_CODE)
                    .containsEntry("inProgress", true)
                    .containsEntry("replayable", false);

            var unknownResponse = handler.handleConflict(
                    new IdempotencyOutcomeUnknownException(IdempotencyScope.of("ci.release.push"),
                            IdempotencyKey.of("k-3"), "HTTP_504", "Gateway timeout"));
            assertThat(unknownResponse.getStatusCode().value()).isEqualTo(409);
            assertThat(unknownResponse.getBody()).isNotNull();
            assertThat(unknownResponse.getBody().getType()).isEqualTo(IdempotencyProblemMapper.TYPE_OUTCOME_UNKNOWN);
            assertThat(unknownResponse.getBody().getTitle()).isEqualTo("Idempotency outcome unknown");
            assertThat(unknownResponse.getBody().getDetail()).contains("cannot be automatically replayed");
            assertThat(unknownResponse.getBody().getProperties())
                    .containsEntry("code", IdempotencyOutcomeUnknownException.PROBLEM_CODE)
                    .containsEntry("replayable", false)
                    .containsEntry("reconciliationRequired", true);

            // Simplified Chinese localization check.
            LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
            var zhUnknown = handler.handleConflict(
                    new IdempotencyOutcomeUnknownException(IdempotencyScope.of("ci.release.push"),
                            IdempotencyKey.of("k-3"), "HTTP_504", "Gateway timeout"));
            assertThat(zhUnknown.getBody()).isNotNull();
            assertThat(zhUnknown.getBody().getTitle()).isEqualTo("幂等执行结果未确认");
            assertThat(zhUnknown.getBody().getDetail()).contains("禁止自动重放");
        });
    }
}
