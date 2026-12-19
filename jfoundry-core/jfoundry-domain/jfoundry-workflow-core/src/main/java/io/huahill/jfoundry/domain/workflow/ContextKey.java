package io.huahill.jfoundry.domain.workflow;

import java.util.HashSet;
import java.util.Objects;
import java.util.function.Function;

/// A wire name stays stable across Java constant renames.
public record ContextKey<T>(String name, ContextCodec<T> codec) {
    public ContextKey {
        if (name.isBlank()) throw new IllegalArgumentException("Blank context key");
        Objects.requireNonNull(codec);
    }

    public static ContextKey<String> stringKey(String name) {
        return new ContextKey<>(name, ContextCodec.of(Function.identity(), Function.identity()));
    }

    public static ContextKey<Long> longKey(String name) {
        return new ContextKey<>(name, ContextCodec.of(Object::toString, Long::valueOf));
    }

    public static ContextKey<Boolean> booleanKey(String name) {
        return new ContextKey<>(name, ContextCodec.of(Object::toString, value -> switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Invalid boolean for " + name);
        }));
    }

    public static void validate(ContextKey<?>... keys) {
        var names = new HashSet<String>();
        for (var key : keys) {
            if (!names.add(key.name())) throw new IllegalArgumentException("Duplicate context key: " + key.name());
        }
    }
}
