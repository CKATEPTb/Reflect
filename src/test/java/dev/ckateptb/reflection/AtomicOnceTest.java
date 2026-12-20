package dev.ckateptb.reflection;

import dev.ckateptb.reflection.atomic.AtomicOnce;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

class AtomicOnceTest {
    @Test
    void cachesBothNonNullAndNullResults() {
        var once = new AtomicOnce<Object>();
        Object result = once.getOrCompute(Object::new);
        assertSame(result, once.getOrCompute(() -> fail("computed twice")));

        var empty = new AtomicOnce<Object>();
        assertNull(empty.getOrCompute(() -> null));
        assertNull(empty.getOrCompute(() -> fail("computed twice")));
    }

    @Test
    void failuresAreNotRetried() {
        var once = new AtomicOnce<Object>();
        var failure = new IllegalStateException();
        assertSame(failure, assertThrows(ExecutionException.class, () -> once.getOrCompute(() -> {
            throw failure;
        })).getCause());
        assertSame(failure, assertThrows(ExecutionException.class, () -> once.getOrCompute(Object::new)).getCause());
    }
}
