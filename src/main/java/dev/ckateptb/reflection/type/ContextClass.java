package dev.ckateptb.reflection.type;


import dev.ckateptb.reflection.Reflect;
import dev.ckateptb.reflection.constructor.IReflectConstructor;
import dev.ckateptb.reflection.field.ContextField;
import dev.ckateptb.reflection.field.IReflectField;
import dev.ckateptb.reflection.method.ContextMethod;
import dev.ckateptb.reflection.method.IReflectMethod;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.lang.annotation.Annotation;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Contextual implementation of {@link IReflectClass} that binds
 * a specific instance value to reflective operations.
 * <p>
 * Delegates class-level introspection to a {@link ReflectClass} while
 * returning context-aware field and method wrappers that operate on the bound instance.
 * </p>
 *
 * @param <T> the type of the bound instance
 */
@RequiredArgsConstructor
public class ContextClass<T> implements IReflectClass<T> {
    /**
     * An explicit type from setValue(), or null to infer the runtime type on demand.
     */
    private final ReflectClass<T> delegate;
    /**
     * The bound instance value used by context-aware fields and methods.
     */
    @Getter
    private final T value;

    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("unchecked")
    public Class<T> getType() {
        return this.delegate == null ? (Class<T>) this.value.getClass() : this.delegate.getType();
    }

    private IReflectClass<T> metadata() {
        return this.delegate == null ? Reflect.on(this.getType()) : this.delegate;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Returns context-wrapped fields for the bound instance.
     * </p>
     */
    @Override
    public Collection<IReflectField<?>> getFieldsByFilter(Predicate<IReflectField<?>> filter) {
        return this.metadata().getFields().stream().filter(filter)
                .map(field -> ContextField.bind(field, this))
                .collect(Collectors.toUnmodifiableList());
    }

    @Override
    public <R> Optional<IReflectField<R>> findFieldWithName(String name) {
        if (getClass() != ContextClass.class) return IReflectClass.super.findFieldWithName(name);
        return this.metadata().<R>findFieldWithName(name).map(field -> ContextField.bind(field, this));
    }

    @Override
    public <R> IReflectField<R> getFieldWithName(String name) {
        if (getClass() != ContextClass.class) return IReflectClass.super.getFieldWithName(name);
        return ContextField.bind(this.metadata().getFieldWithName(name), this);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Returns context-wrapped methods for the bound instance.
     * </p>
     */
    @Override
    public Collection<IReflectMethod<?>> getMethodsByFilter(Predicate<IReflectMethod<?>> filter) {
        return this.metadata().getMethods().stream().filter(filter)
                .map(method -> ContextMethod.bind(method, this))
                .collect(Collectors.toUnmodifiableList());
    }

    @Override
    public Optional<IReflectMethod<?>> findMethodWithNameAndParameters(String name, Class<?>... params) {
        if (getClass() != ContextClass.class) return IReflectClass.super.findMethodWithNameAndParameters(name, params);
        return this.metadata().findMethodWithNameAndParameters(name, params).map(method -> ContextMethod.bind(method, this));
    }

    @Override
    public IReflectMethod<?> getMethodWithNameAndParameters(String name) {
        if (getClass() != ContextClass.class) return IReflectClass.super.getMethodWithNameAndParameters(name);
        return ContextMethod.bind(this.metadata().getMethodWithNameAndParameters(name), this);
    }

    @Override
    public IReflectMethod<?> getMethodWithNameAndParameters(String name, Class<?> parameter) {
        if (getClass() != ContextClass.class) return IReflectClass.super.getMethodWithNameAndParameters(name, parameter);
        return ContextMethod.bind(this.metadata().getMethodWithNameAndParameters(name, parameter), this);
    }

    @Override
    public IReflectMethod<?> getMethodWithNameAndParameters(String name, Class<?>... params) {
        if (getClass() != ContextClass.class) return IReflectClass.super.getMethodWithNameAndParameters(name, params);
        return ContextMethod.bind(this.metadata().getMethodWithNameAndParameters(name, params), this);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Delegates constructor retrieval; constructors are not context-bound.
     * </p>
     */
    @Override
    public Collection<IReflectConstructor<T>> getConstructorsByFilter(Predicate<IReflectConstructor<T>> filter) {
        return this.metadata().getConstructorsByFilter(filter);
    }

    @Override
    public Collection<IReflectConstructor<T>> getConstructors() {
        if (getClass() != ContextClass.class) return IReflectClass.super.getConstructors();
        return this.metadata().getConstructors();
    }

    @Override
    public IReflectConstructor<T> getConstructorWithParameters(Class<?> parameter) {
        if (getClass() != ContextClass.class) return IReflectClass.super.getConstructorWithParameters(parameter);
        return this.metadata().getConstructorWithParameters(parameter);
    }

    @Override
    public Optional<IReflectConstructor<T>> findConstructorWithParameters(Class<?>... params) {
        if (getClass() != ContextClass.class) return IReflectClass.super.findConstructorWithParameters(params);
        return this.metadata().findConstructorWithParameters(params);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Delegates value binding to the underlying reflector.
     * </p>
     */
    @Override
    public IReflectClass<T> setValue(T instance) {
        return this.metadata().setValue(instance);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getModifiers() {
        return this.metadata().getModifiers();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isAnnotationPresent(Class<? extends Annotation> annotation) {
        return this.metadata().isAnnotationPresent(annotation);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public <A extends Annotation> A getAnnotation(Class<A> annotation) {
        return this.metadata().getAnnotation(annotation);
    }

    /**
     * {@inheritDoc}
     *
     * @return the name of the class
     */
    @Override
    public String getName() {
        return this.metadata().getName();
    }

    /**
     * Returns the simple name of the underlying class as given in the
     * source code. Returns an empty string if the underlying class is
     * anonymous.
     *
     * <p>The simple name of an array is the simple name of the
     * component type with "[]" appended.  In particular the simple
     * name of an array whose component type is anonymous is "[]".
     *
     * @return the simple name of the underlying class
     */
    @Override
    public String getSimpleName() {
        return this.metadata().getSimpleName();
    }
}
