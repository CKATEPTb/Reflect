package dev.ckateptb.reflection.processor;


import lombok.SneakyThrows;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Function;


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
        Warmup warmup = new Warmup(field);
        this.getter = warmup;
        this.setter = warmup.readOnly ? readOnly(field) : warmup;
    }

    // Both bindings are replaced after warmup. No counters or initialization checks
    // remain in the steady-state get/set path.
    private final class Warmup implements Function<Object, T>, BiConsumer<Object, T> {
        private final Field field;
        private final boolean readOnly;
        private final AtomicInteger remaining = new AtomicInteger(SPECIALIZE_AFTER);
        private volatile MethodHandle read;
        private volatile MethodHandle write;

        Warmup(Field field) {
            this.field = field;
            this.readOnly = Modifier.isFinal(field.getModifiers());
        }

        @Override
        public T apply(Object target) {
            MethodHandle handle = read;
            if (handle == null) handle = link(true);
            if (handle == null) return getter.apply(target);
            if (remaining.decrementAndGet() == 0) finish();
            return invokeGetter(handle, target);
        }

        @Override
        public void accept(Object target, T value) {
            MethodHandle handle = write;
            if (handle == null) handle = link(false);
            if (handle == null) {
                setter.accept(target, value);
                return;
            }
            if (remaining.decrementAndGet() == 0) finish();
            invokeSetter(handle, target, value);
        }

        // Only resolve the requested direction. Invoking a static handle can run
        // <clinit> and reenter this processor, so always invoke outside the lock.
        private synchronized MethodHandle link(boolean reading) {
            MethodHandle cached = reading ? read : write;
            if (cached != null) return cached;
            boolean accessible = field.trySetAccessible();
            try {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                MethodHandle handle = reading ? lookup.unreflectGetter(field) : lookup.unreflectSetter(field);
                if (Modifier.isStatic(field.getModifiers())) {
                    handle = MethodHandles.dropArguments(handle, 0, Object.class);
                }
                // Keep invokeExact in the specialized accessor: adapting there on every
                // call can prevent HotSpot from eliminating primitive boxing.
                if (reading) {
                    read = handle.asType(MethodType.genericMethodType(1));
                    return read;
                }
                write = handle.asType(MethodType.methodType(void.class, Object.class, Object.class));
                return write;
            } catch (IllegalAccessException e) {
                FieldProcessor<T> fallback = reflective(field, accessible, readOnly);
                getter = fallback.getter;
                setter = fallback.setter;
                return null;
            }
        }

        private void finish() {
            if (read == null && link(true) == null) return;
            if (!readOnly && write == null && link(false) == null) return;
            specialize(field, read, write);
        }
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
