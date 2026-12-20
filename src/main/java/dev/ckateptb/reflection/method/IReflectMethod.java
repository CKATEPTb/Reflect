package dev.ckateptb.reflection.method;

import dev.ckateptb.reflection.parameter.ReflectParameter;
import dev.ckateptb.reflection.type.IReflectClass;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Reflective representation of a method, providing metadata access,
 * parameter inspection, invocation, and return-type handling.
 *
 * @param <T> the return type of the method when invoked
 */
public interface IReflectMethod<T> extends IReflectClass<T> {
    /**
     * Retrieves the underlying raw {@link Method} instance.
     *
     * @return the raw Method
     */
    Method getRaw();

    /**
     * Resolves the raw method for typed calls without boxing or an argument array.
     * Resolve once and reuse the handle. For instance methods the first argument is
     * the receiver, even when this reflector is bound to an instance.
     *
     * @return the unbound method handle with the original Java signature
     * @throws IllegalAccessException if the method is not accessible to Reflect
     */
    default MethodHandle unreflect() throws IllegalAccessException {
        Method method = this.getRaw();
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        try {
            return lookup.unreflect(method);
        } catch (IllegalAccessException e) {
            return MethodHandles.privateLookupIn(method.getDeclaringClass(), lookup).unreflect(method);
        }
    }

    /**
     * Gets the name of the method as declared.
     *
     * @return the method name
     */
    String getName();

    /**
     * Invokes this method without allocating a varargs array at the call site.
     *
     * @return the wrapped result, or {@code null} for a null or void result
     */
    default IReflectClass<T> invoke() {
        return this.invoke(ReflectMethod.EMPTY_ARGUMENTS);
    }

    /**
     * Invokes this method with one argument.
     * @param argument the argument
     * @return the wrapped result, or {@code null} for a null or void result
     */
    default IReflectClass<T> invoke(Object argument) {
        return this.invoke(new Object[]{argument});
    }

    /**
     * Invokes this method with two arguments.
     * @param first the first argument
     * @param second the second argument
     * @return the wrapped result, or {@code null} for a null or void result
     */
    default IReflectClass<T> invoke(Object first, Object second) {
        return this.invoke(new Object[]{first, second});
    }

    /**
     * Invokes this method on a bound instance or statically if applicable,
     * with the provided arguments, returning a reflective handle to the result.
     *
     * @param args the arguments to pass to the method
     * @return an {@link IReflectClass} wrapping the method's return value
     */
    IReflectClass<T> invoke(Object... args);

    /**
     * Retrieves a reflective handle to the method's declared return type.
     *
     * @param <R> the return type
     * @return an {@link IReflectClass} representing the return type
     */
    <R> IReflectClass<R> getReturnType();

    /**
     * Retrieves all parameters of the method.
     *
     * @return a collection of {@link ReflectParameter} for each parameter
     */
    default Collection<ReflectParameter<?>> getParameters() {
        return this.getParameters(param -> true);
    }

    /**
     * Retrieves parameters matching the given filter.
     *
     * @param filter predicate to apply to each parameter
     * @return a collection of {@link ReflectParameter} instances satisfying the filter
     */
    Collection<ReflectParameter<?>> getParameters(Predicate<ReflectParameter<?>> filter);

    /**
     * Finds the first parameter matching the given filter.
     *
     * @param filter predicate to apply to each parameter
     * @return an Optional containing the first {@link ReflectParameter} satisfying the filter
     */
    default Optional<ReflectParameter<?>> findFirstParameter(Predicate<ReflectParameter<?>> filter) {
        return this.getParameters(filter).stream().findFirst();
    }

    /**
     * Retrieves the first parameter matching the given filter.
     *
     * @param filter predicate to apply to each parameter
     * @return the first {@link ReflectParameter} satisfying the filter
     * @throws java.util.NoSuchElementException if no parameter matches
     */
    default ReflectParameter<?> getFirstParameter(Predicate<ReflectParameter<?>> filter) {
        return this.findFirstParameter(filter).orElseThrow();
    }

    /**
     * Finds the last parameter matching the given filter.
     *
     * @param filter predicate to apply to each parameter
     * @return an Optional containing the last {@link ReflectParameter} satisfying the filter
     */
    default Optional<ReflectParameter<?>> findLastParameter(Predicate<ReflectParameter<?>> filter) {
        return this.getParameters(filter).stream().reduce((a, b) -> b);
    }

    /**
     * Retrieves the last parameter matching the given filter.
     *
     * @param filter predicate to apply to each parameter
     * @return the last {@link ReflectParameter} satisfying the filter
     * @throws java.util.NoSuchElementException if no parameter matches
     */
    default ReflectParameter<?> getLastParameter(Predicate<ReflectParameter<?>> filter) {
        return this.findLastParameter(filter).orElseThrow();
    }

    /**
     * {@inheritDoc}
     * <p>
     * Not supported for methods; always deprecated.
     * </p>
     *
     * @deprecated use {@link #invoke(Object...)} instead
     */
    @Override
    @Deprecated
    T getValue();

    /**
     * Retrieves a reflective handle to the declaring class of this method.
     *
     * @param <R> the type of the declaring class
     * @return an {@link IReflectClass} representing the declaring class
     */
    <R> IReflectClass<R> getDeclaringClass();

    /**
     * Casts this reflective handle to another type without changing underlying value.
     *
     * @param <R>  target type
     * @param type class object of the target type (ignored)
     * @return this instance as {@code IReflectMethod<R>}
     */
    default <R> IReflectMethod<R> cast(Class<R> type) {
        return this.cast();
    }

    /**
     * Casts this reflective handle to another type without changing underlying value.
     *
     * @param <R> target type
     * @return this instance as {@code IReflectMethod<R>}
     */
    @SuppressWarnings("unchecked")
    default <R> IReflectMethod<R> cast() {
        return (IReflectMethod<R>) this;
    }
}
