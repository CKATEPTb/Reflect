package dev.ckateptb.reflection.constructor;

import dev.ckateptb.reflection.Reflect;
import dev.ckateptb.reflection.atomic.AtomicOnce;
import dev.ckateptb.reflection.field.IReflectField;
import dev.ckateptb.reflection.method.IReflectMethod;
import dev.ckateptb.reflection.parameter.ReflectParameter;
import dev.ckateptb.reflection.processor.MethodProcessor;
import dev.ckateptb.reflection.type.IReflectClass;
import lombok.Getter;

import java.lang.annotation.Annotation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.Collection;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Concrete implementation of {@link IReflectConstructor}, providing reflective
 * access to a constructor's metadata, parameter inspection, invocation,
 * and return-type handling for creating new instances.
 *
 * <p>Delegates class-level introspection to an underlying {@link IReflectClass}
 * for metadata queries, and uses the same fixed-arity adapters as methods.</p>
 *
 * @param <T> the type constructed by this constructor
 */
public class ReflectConstructor<T> implements IReflectConstructor<T> {
    static final Object[] EMPTY_ARGUMENTS = new Object[0];
    /**
     * The underlying raw {@link Constructor} instance.
     */
    @Getter
    private final Constructor<T> raw;
    /**
     * Reflective handle for the constructor's declaring class.
     */
    private final IReflectClass<T> type;

    /**
     * Lazy, thread-safe holder for the constructor's invocation adapter.
     * <p>
     * The first caller computes and installs the processor once; concurrent callers
     * wait for completion and reuse the same instance. Computation runs synchronously
     * in the winning thread (no background threads).
     */
    private final AtomicOnce<MethodProcessor<T>> processor = new AtomicOnce<>();
    // Keep the initialized adapter directly on the member, as in ReflectMethod.
    private volatile MethodProcessor<T> linked;

    /**
     * Constructs a new ReflectConstructor wrapper for the given raw constructor.
     *
     * @param raw the constructor to wrap
     */
    public ReflectConstructor(Constructor<T> raw) {
        this.raw = raw;
        this.type = Reflect.on(raw.getDeclaringClass());
    }

    /**
     * {@inheritDoc}
     * <p>Delegates to the declaring class reflector.</p>
     */
    @Override
    public Collection<IReflectField<?>> getFieldsByFilter(Predicate<IReflectField<?>> filter) {
        return this.type.getFieldsByFilter(filter);
    }

    /**
     * {@inheritDoc}
     * <p>Delegates to the declaring class reflector.</p>
     */
    @Override
    public Collection<IReflectMethod<?>> getMethodsByFilter(Predicate<IReflectMethod<?>> filter) {
        return this.type.getMethodsByFilter(filter);
    }

    /**
     * {@inheritDoc}
     * <p>Delegates to the declaring class reflector.</p>
     */
    @Override
    public Collection<IReflectConstructor<T>> getConstructorsByFilter(Predicate<IReflectConstructor<T>> filter) {
        return this.type.getConstructorsByFilter(filter);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Class<T> getType() {
        return this.type.getType();
    }

    private MethodProcessor<T> invoker() {
        MethodProcessor<T> current = this.linked;
        if (current != null) return current;
        current = this.processor.getOrCompute(this::createProcessor);
        this.linked = current;
        return current;
    }

    @Override
    public IReflectClass<T> invoke() {
        if (getClass() != ReflectConstructor.class) return IReflectConstructor.super.invoke();
        return this.type.setValue(this.invoker().invokeZero(null));
    }

    @Override
    public IReflectClass<T> invoke(Object argument) {
        if (getClass() != ReflectConstructor.class) return IReflectConstructor.super.invoke(argument);
        return this.type.setValue(this.invoker().invokeOne(null, argument));
    }

    @Override
    public IReflectClass<T> invoke(Object first, Object second) {
        if (getClass() != ReflectConstructor.class) return IReflectConstructor.super.invoke(first, second);
        return this.type.setValue(this.invoker().invokeTwo(null, first, second));
    }

    @Override
    public IReflectClass<T> invoke(Object... args) {
        return this.type.setValue(this.invoker().invoke(null, args));
    }

    @SuppressWarnings("unchecked")
    private MethodProcessor<T> createProcessor() {
        this.raw.trySetAccessible();
        Class<?> owner = this.raw.getDeclaringClass();
        Module caller = ReflectConstructor.class.getModule();
        if (!caller.canRead(owner.getModule()) || !owner.getModule().isOpen(owner.getPackageName(), caller)) {
            return this.reflectiveProcessor();
        }
        try {
            MethodHandle handle = MethodHandles.lookup().unreflectConstructor(this.raw);
            if (!handle.isVarargsCollector()) return MethodProcessor.link(owner, handle, false);
            return new MethodProcessor<>((ignored, params) -> {
                try {
                    return (T) handle.invokeWithArguments(params);
                } catch (Throwable e) {
                    throw new RuntimeException(e);
                }
            });
        } catch (IllegalAccessException e) {
            return this.reflectiveProcessor();
        }
    }

    private MethodProcessor<T> reflectiveProcessor() {
        return new MethodProcessor<>((ignored, params) -> {
            try {
                return this.raw.newInstance(params);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("unchecked")
    public <R> IReflectClass<R> getReturnType() {
        return (IReflectClass<R>) this.type;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Collection<ReflectParameter<?>> getParameters(Predicate<ReflectParameter<?>> filter) {
        return Arrays.stream(this.raw.getParameters()).map(ReflectParameter::new).filter(filter)
                .collect(Collectors.toUnmodifiableList());
    }

    /**
     * {@inheritDoc}
     * <p>Deprecated in favor of {@link #invoke(Object...)}, not supported for constructors.</p>
     */
    @Override
    @Deprecated
    public T getValue() {
        return this.type.getValue();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public IReflectClass<T> setValue(T value) {
        return this.type.setValue(value);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isAnnotationPresent(Class<? extends Annotation> annotation) {
        return this.raw.isAnnotationPresent(annotation);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public <A extends Annotation> A getAnnotation(Class<A> annotation) {
        return this.raw.getAnnotation(annotation);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getModifiers() {
        return this.raw.getModifiers();
    }

    /**
     * {@inheritDoc}
     *
     * @return the name of the constructor
     */
    @Override
    public String getName() {
        return this.raw.getName();
    }

    /**
     * Casts this reflective handle to another type without changing underlying value.
     *
     * @param <R>  target type
     * @param type class object of the target type (ignored)
     * @return this instance as {@code ReflectConstructor<R>}
     */
    public <R> ReflectConstructor<R> cast(Class<R> type) {
        return this.cast();
    }

    /**
     * Casts this reflective handle to another type without changing underlying value.
     *
     * @param <R> target type
     * @return this instance as {@code ContextMethod<R>}
     */
    @SuppressWarnings("unchecked")
    public <R> ReflectConstructor<R> cast() {
        return (ReflectConstructor<R>) this;
    }
}
