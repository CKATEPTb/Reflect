package dev.ckateptb.reflection.processor;

import dev.ckateptb.reflection.atomic.AtomicOnce;
import lombok.SneakyThrows;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Receiver-independent field access. The getter and setter may be specialized after
 * repeated use; both versions have the same access, conversion and memory semantics.
 *
 * @param <T> the field value type
 */
public class FieldProcessor<T> {
    // Avoid defining a class for every field touched by a one-off inspection or bulk scan.
    private static final int SPECIALIZE_AFTER = 256;
    private volatile Function<Object, T> getter;
    private volatile BiConsumer<Object, T> setter;

    /**
     * Creates a processor backed by custom access functions.
     * @param getter the field reader
     * @param setter the field writer
     */
    public FieldProcessor(Function<Object, T> getter, BiConsumer<Object, T> setter) {
        this.getter = getter;
        this.setter = setter;
    }

    /**
     * Prepares lazy access without binding a receiver or changing field accessibility.
     * @param field the field to access
     */
    public FieldProcessor(Field field) {
        AtomicOnce<FieldProcessor<T>> initial = new AtomicOnce<>();
        Supplier<FieldProcessor<T>> linker = () -> link(field);
        // Keep the temporary adapters out of the hot get/set call sites' type profiles.
        this.getter = target -> initial.getOrCompute(linker).getter.apply(target);
        this.setter = (target, value) -> initial.getOrCompute(linker).setter.accept(target, value);
    }

    private FieldProcessor<T> link(Field field) {
        boolean accessible = field.trySetAccessible();
        boolean isStatic = Modifier.isStatic(field.getModifiers());
        boolean readOnly = Modifier.isFinal(field.getModifiers());
        try {
            // A static VarHandle can run <clinit> before the processor is published and
            // deadlock if the initializer accesses this same field through Reflect.
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            MethodHandle read = lookup.unreflectGetter(field);
            MethodHandle write = readOnly ? null : lookup.unreflectSetter(field);
            if (isStatic) {
                read = MethodHandles.dropArguments(read, 0, Object.class);
                if (write != null) write = MethodHandles.dropArguments(write, 0, Object.class);
            }
            return warmup(field, read.asType(MethodType.genericMethodType(1)),
                    write == null ? null : write.asType(MethodType.methodType(void.class, Object.class, Object.class)));
        } catch (IllegalAccessException e) {
            FieldProcessor<T> fallback = reflective(field, accessible, readOnly);
            this.getter = fallback.getter;
            this.setter = fallback.setter;
            return fallback;
        }
    }

    private FieldProcessor<T> warmup(Field field, MethodHandle read, MethodHandle write) {
        AtomicInteger remaining = new AtomicInteger(SPECIALIZE_AFTER);
        return new FieldProcessor<>(target -> {
            if (remaining.decrementAndGet() == 0) specialize(field, read, write);
            return invokeGetter(read, target);
        }, write == null ? readOnly(field) : (target, value) -> {
            if (remaining.decrementAndGet() == 0) specialize(field, read, write);
            invokeSetter(write, target, value);
        });
    }

    @SuppressWarnings("unchecked")
    private void specialize(Field field, MethodHandle read, MethodHandle write) {
        Object accessor = FieldAccess.link(field, read, write);
        // Drop the warmup counter even if the VM cannot define a specialized accessor.
        this.getter = accessor == null ? target -> invokeGetter(read, target) : (Function<Object, T>) accessor;
        if (write == null) {
            this.setter = readOnly(field);
        } else {
            this.setter = accessor == null ? (target, value) -> invokeSetter(write, target, value)
                    : (BiConsumer<Object, T>) accessor;
        }
    }

    @SneakyThrows
    @SuppressWarnings("unchecked")
    private static <T> T invokeGetter(MethodHandle handle, Object target) {
        return (T) handle.invokeExact(target);
    }

    @SneakyThrows
    private static void invokeSetter(MethodHandle handle, Object target, Object value) {
        handle.invokeExact(target, value);
    }

    private static <T> BiConsumer<Object, T> readOnly(Field field) {
        return (target, value) -> {
            throw new UnsupportedOperationException("Cannot write final field " + field);
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> FieldProcessor<T> reflective(Field field, boolean accessible, boolean readOnly) {
        return new FieldProcessor<>(target -> {
            if (!accessible && !field.canAccess(target)) field.setAccessible(true);
            try {
                return (T) field.get(target);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }, readOnly ? readOnly(field) : (target, value) -> {
            if (!accessible && !field.canAccess(target)) field.setAccessible(true);
            try {
                field.set(target, value);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    /**
     * Retrieves the field value from the given target instance.
     * @param target the instance from which to get the field value
     * @return the field value
     */
    public T get(Object target) {
        return this.getter.apply(target);
    }

    /**
     * Sets the field value on the given target instance.
     * @param target the instance on which to set the field value
     * @param value the value to set
     */
    public void set(Object target, T value) {
        this.setter.accept(target, value);
    }
}
