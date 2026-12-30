package io.huahill.jfoundry.autoconfigure.idempotency;

import io.huahill.jfoundry.application.idempotency.IdempotencyConflictException;
import io.huahill.jfoundry.application.idempotency.IdempotencyInProgressException;
import io.huahill.jfoundry.application.idempotency.IdempotencyOutcomeUnknownException;
import io.huahill.jfoundry.problem.ProblemDescriptor;
import io.huahill.jfoundry.problem.ProblemMapper;
import io.huahill.jfoundry.problem.ProblemMessageResolver;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/// Maps idempotency exceptions to explicit RFC 9457 Problem Details descriptors.
///
/// - {@link IdempotencyConflictException} -> HTTP 409 ({@code urn:jfoundry:problem:idempotency-conflict}, {@code replayable=false})
/// - {@link IdempotencyInProgressException} -> HTTP 409 ({@code urn:jfoundry:problem:idempotency-in-progress}, {@code inProgress=true}, {@code replayable=false})
/// - {@link IdempotencyOutcomeUnknownException} -> HTTP 409 ({@code urn:jfoundry:problem:idempotency-outcome-unknown}, {@code replayable=false}, {@code reconciliationRequired=true})
public final class IdempotencyProblemMapper implements ProblemMapper {

    public static final URI TYPE_CONFLICT = URI.create("urn:jfoundry:problem:idempotency-conflict");
    public static final URI TYPE_IN_PROGRESS = URI.create("urn:jfoundry:problem:idempotency-in-progress");
    public static final URI TYPE_OUTCOME_UNKNOWN = URI.create("urn:jfoundry:problem:idempotency-outcome-unknown");

    private final ProblemMessageResolver messages;
    private final Supplier<Locale> localeSupplier;

    public IdempotencyProblemMapper() {
        this(ProblemMessageResolver.framework(), () -> Locale.ROOT);
    }

    public IdempotencyProblemMapper(ProblemMessageResolver messages, Supplier<Locale> localeSupplier) {
        this.messages = Objects.requireNonNull(messages, "messages must not be null");
        this.localeSupplier = Objects.requireNonNull(localeSupplier, "localeSupplier must not be null");
    }

    @Override
    public Optional<ProblemDescriptor> map(Exception exception) {
        Objects.requireNonNull(exception, "exception must not be null");
        Locale locale = localeSupplier.get();

        if (exception instanceof IdempotencyConflictException conflict) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put("code", IdempotencyConflictException.PROBLEM_CODE);
            extensions.put("args", conflict.problemArguments());
            extensions.put("replayable", false);
            return Optional.of(new ProblemDescriptor(
                    TYPE_CONFLICT,
                    resolveTitle("problem.idempotency-conflict.title", "Idempotency conflict", locale),
                    409,
                    resolveDetail(IdempotencyConflictException.PROBLEM_CODE, conflict.problemArguments(),
                            conflict.getMessage(), locale),
                    Map.copyOf(extensions)));
        }

        if (exception instanceof IdempotencyInProgressException inProgress) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put("code", IdempotencyInProgressException.PROBLEM_CODE);
            extensions.put("args", inProgress.problemArguments());
            extensions.put("replayable", false);
            extensions.put("inProgress", true);
            return Optional.of(new ProblemDescriptor(
                    TYPE_IN_PROGRESS,
                    resolveTitle("problem.idempotency-in-progress.title", "Idempotent request in progress", locale),
                    409,
                    resolveDetail(IdempotencyInProgressException.PROBLEM_CODE, inProgress.problemArguments(),
                            inProgress.getMessage(), locale),
                    Map.copyOf(extensions)));
        }

        if (exception instanceof IdempotencyOutcomeUnknownException unknown) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put("code", IdempotencyOutcomeUnknownException.PROBLEM_CODE);
            extensions.put("args", unknown.problemArguments());
            extensions.put("replayable", false);
            extensions.put("reconciliationRequired", true);
            return Optional.of(new ProblemDescriptor(
                    TYPE_OUTCOME_UNKNOWN,
                    resolveTitle("problem.idempotency-outcome-unknown.title", "Idempotency outcome unknown", locale),
                    409,
                    resolveDetail(IdempotencyOutcomeUnknownException.PROBLEM_CODE, unknown.problemArguments(),
                            unknown.getMessage(), locale),
                    Map.copyOf(extensions)));
        }

        return Optional.empty();
    }

    private String resolveTitle(String key, String fallback, Locale locale) {
        return messages.resolve(key, locale, List.of()).orElse(fallback);
    }

    private String resolveDetail(String code, List<Object> args, String fallback, Locale locale) {
        return messages.resolve(code, locale, args).orElse(fallback);
    }
}
