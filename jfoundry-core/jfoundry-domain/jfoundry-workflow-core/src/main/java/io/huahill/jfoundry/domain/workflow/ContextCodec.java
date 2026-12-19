package io.huahill.jfoundry.domain.workflow;

import java.util.Objects;
import java.util.function.Function;

/// A deterministic wire format selected by the caller, with no reflective type discovery.
public interface ContextCodec<T> {
    String encode(T value);
    T decode(String value);

    static <T> ContextCodec<T> of(Function<T, String> write, Function<String, T> read) {
        Objects.requireNonNull(write);
        Objects.requireNonNull(read);
        return new ContextCodec<>() {
            public String encode(T value) { return write.apply(Objects.requireNonNull(value)); }
            public T decode(String value) { return read.apply(Objects.requireNonNull(value)); }
        };
    }
}
