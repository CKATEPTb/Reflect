package dev.ckateptb.reflection.method;

import dev.ckateptb.reflection.Reflect;
import dev.ckateptb.reflection.atomic.AtomicOnce;
import dev.ckateptb.reflection.constructor.IReflectConstructor;
import dev.ckateptb.reflection.field.IReflectField;
import dev.ckateptb.reflection.parameter.ReflectParameter;
import dev.ckateptb.reflection.processor.MethodProcessor;
import dev.ckateptb.reflection.type.ContextClass;
import dev.ckateptb.reflection.type.IReflectClass;
import dev.ckateptb.reflection.type.ReflectClass;
import lombok.Getter;

import java.lang.annotation.Annotation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collection;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Concrete implementation of {@link IReflectMethod}, providing reflective
 * access to a method's metadata, parameter inspection, invocation,
 * and return-type handling within optionally bound contexts.
 *
 * @param <T> the return type of the method when invoked
 */
public class ReflectMethod<T> implements IReflectMethod<T> {
    static final Object[] EMPTY_ARGUMENTS = new Object[0];
    /**
     * The underlying raw {@link Method} instance.
     */
    @Getter
    private final Method raw;

    /**
     * Reflective representation of the method's return type, used for chaining.
     */
    private final ReflectClass<T> type;

    /**
     * Lazy, thread-safe holder of the {@link MethodProcessor} instance.
     * <p>
     * Computed at most once: the first caller runs the supplier synchronously;
     * concurrent callers wait and reuse the same instance. No background threads.
     * </p>
     */
    private final AtomicOnce<MethodProcessor<T>> processor;
    // Bindings share initialization but reused members need only one pointer load.
    private volatile MethodProcessor<T> linked;

    /**
     * Constructs a new ReflectMethod for the specified raw method.
     *
     * @param raw the method to wrap
     */
    @SuppressWarnings("unchecked")
    public ReflectMethod(Method raw) {
        this.raw = raw;
        this.type = (ReflectClass<T>) Reflect.on(raw.getReturnType());
        this.processor = new AtomicOnce<>();
    }

    ReflectMethod(ReflectMethod<T> method) {
        this.raw = method.raw;
        this.type = method.type;
        this.processor = method.processor;
    }

    /**
     * {@inheritDoc}
     *
     * @return the name of the method
     */
    public String getName() {
        return this.raw.getName();
    }

    /**
     * {@inheritDoc}
     */
    @SuppressWarnings("unchecked")
    public <R> IReflectClass<R> getDeclaringClass() {
        return (IReflectClass<R>) Reflect.on(this.raw.getDeclaringClass());
    }

    private MethodProcessor<T> invoker() {
        MethodProcessor<T> current = this.linked;
        if (current != null) return current;
        Method method = this.raw;
        current = this.processor.getOrCompute(() -> createProcessor(method));
        this.linked = current;
        return current;
    }

    Object receiver() {
        return getClass() == ReflectMethod.class || this.isStatic() ? null : this.getDeclaringClass().getValue();
    }

    // invoke(...).getValue() does not need to resolve the result's runtime class.
    private static <R> IReflectClass<R> result(R value) {
        return value == null ? null : new ContextClass<>(null, value);
    }

    // External subclasses may intercept calls by overriding the original varargs method.
    private boolean useFixedCalls() {
        return getClass() == ReflectMethod.class || getClass() == ContextMethod.class;
    }

    @Override
    public IReflectClass<T> invoke() {
        if (!this.useFixedCalls()) return IReflectMethod.super.invoke();
        return result(this.invoker().invokeZero(this.receiver()));
    }

    @Override
    public IReflectClass<T> invoke(Object argument) {
        if (!this.useFixedCalls()) return IReflectMethod.super.invoke(argument);
        return result(this.invoker().invokeOne(this.receiver(), argument));
    }

    @Override
    public IReflectClass<T> invoke(Object first, Object second) {
        if (!this.useFixedCalls()) return IReflectMethod.super.invoke(first, second);
        return result(this.invoker().invokeTwo(this.receiver(), first, second));
    }

    @Override
    public IReflectClass<T> invoke(Object... args) {
        return result(this.invoker().invoke(this.receiver(), args));
    }

    // The shared processor must never capture a bound context or its receiver.
    @SuppressWarnings("unchecked")
    private static <T> MethodProcessor<T> createProcessor(Method raw) {
        boolean accessible = raw.trySetAccessible();
        Class<?> owner = raw.getDeclaringClass();
        Module caller = ReflectMethod.class.getModule();
        if (!caller.canRead(owner.getModule()) || !owner.getModule().isOpen(owner.getPackageName(), caller)) {
            return reflectiveProcessor(raw, accessible);
        }
        try {
            MethodHandle handle = MethodHandles.lookup().unreflect(raw);
            boolean isStatic = Modifier.isStatic(raw.getModifiers());
            // bindTo used to make instance varargs fixed-arity. Only static varargs collect trailing arguments.
            if (isStatic && raw.isVarArgs()) {
                return new MethodProcessor<>((target, params) -> {
                    try {
                        return (T) handle.invokeWithArguments(params);
                    } catch (Throwable e) {
                        throw new RuntimeException(e);
                    }
                });
            }
            return MethodProcessor.link(owner, handle, !isStatic);
        } catch (IllegalAccessException e) {
            return reflectiveProcessor(raw, accessible);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> MethodProcessor<T> reflectiveProcessor(Method raw, boolean accessible) {
        return new MethodProcessor<>((target, params) -> {
            if (!accessible && !raw.canAccess(target)) raw.setAccessible(true);
            try {
                return (T) raw.invoke(target, params);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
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
     */
    @SuppressWarnings("unchecked")
    public <R> IReflectClass<R> getReturnType() {
        return (IReflectClass<R>) this.type;
    }

    /**
     * {@inheritDoc}
     */
    public Collection<ReflectParameter<?>> getParameters(Predicate<ReflectParameter<?>> filter) {
        return Arrays.stream(this.raw.getParameters()).map(ReflectParameter::new).filter(filter)
                .collect(Collectors.toUnmodifiableList());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Collection<IReflectField<?>> getFieldsByFilter(Predicate<IReflectField<?>> filter) {
        return this.type.getFieldsByFilter(filter);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Collection<IReflectMethod<?>> getMethodsByFilter(Predicate<IReflectMethod<?>> filter) {
        return this.type.getMethodsByFilter(filter);
    }

    /**
     * {@inheritDoc}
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

    /**
     * {@inheritDoc}
     *
     * @deprecated use {@link #invoke(Object...)} instead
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
     * Casts this reflective handle to another type without changing underlying value.
     *
     * @param <R>  target type
     * @param type class object of the target type (ignored)
     * @return this instance as {@code ReflectMethod<R>}
     */
    public <R> ReflectMethod<R> cast(Class<R> type) {
        return this.cast();
    }

    /**
     * Casts this reflective handle to another type without changing underlying value.
     *
     * @param <R> target type
     * @return this instance as {@code ReflectMethod<R>}
     */
    @SuppressWarnings("unchecked")
    public <R> ReflectMethod<R> cast() {
        return (ReflectMethod<R>) this;
    }
}
