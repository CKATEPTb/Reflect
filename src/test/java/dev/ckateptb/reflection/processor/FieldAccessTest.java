package dev.ckateptb.reflection.processor;

import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.BiConsumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FieldAccessTest {
    private static final class Sample {
        private volatile long value;
    }

    @Test
    @SuppressWarnings("unchecked")
    void specializedAccessorIsSharedButNeverCapturesAReceiver() throws ReflectiveOperationException {
        var field = Sample.class.getDeclaredField("value");
        var lookup = MethodHandles.lookup();
        var read = lookup.unreflectGetter(field).asType(MethodType.genericMethodType(1));
        var write = lookup.unreflectSetter(field).asType(MethodType.methodType(void.class, Object.class, Object.class));
        Object linked = FieldAccess.link(field, read, write);
        assertNotNull(linked, "Expected the specialized path, not the generic fallback");
        assertSame(linked, FieldAccess.link(Sample.class.getDeclaredField("value"), read, write));
        var getter = (Function<Object, Object>) linked;
        var setter = (BiConsumer<Object, Object>) linked;
        Sample first = new Sample();
        Sample second = new Sample();
        setter.accept(first, 1234);
        setter.accept(second, 5678L);
        assertEquals(1234L, getter.apply(first));
        assertEquals(5678L, getter.apply(second));
    }

    @Test
    void readOnlyWarmupStillAllowsSubsequentWrites() throws NoSuchFieldException {
        var processor = new FieldProcessor<Object>(Sample.class.getDeclaredField("value"));
        Sample sample = new Sample();
        for (int i = 0; i < 1024; i++) assertEquals(0L, processor.get(sample));
        processor.set(sample, 1234);
        assertEquals(1234L, sample.value);
        assertThrows(NullPointerException.class, () -> processor.set(sample, null));
    }

    @Test
    void writeOnlyWarmupStillAllowsSubsequentReads() throws NoSuchFieldException {
        var processor = new FieldProcessor<Object>(Sample.class.getDeclaredField("value"));
        Sample sample = new Sample();
        for (int i = 0; i < 1024; i++) processor.set(sample, i);
        assertEquals(1023L, processor.get(sample));
        sample.value = 42;
        assertEquals(42L, processor.get(sample));
    }
}
