package dev.ckateptb.reflection.processor;

import java.lang.invoke.LambdaConversionException;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Executable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiFunction;
import java.util.function.Function;

import java.util.function.Supplier;

/**
 * A receiver-independent invocation adapter. Fixed calls avoid creating an argument array;
 * callers supplying an array still use the same linked member.
 *
 * @param <T> the return type of the method invocation
 */
public class MethodProcessor<T> {
    private static final Object[] EMPTY = new Object[0];
    private final BiFunction<Object, Object[], T> invoke;

    /**
     * Creates a processor backed by a general invocation function.
     * @param invoke function accepting the receiver and arguments
     */
    public MethodProcessor(BiFunction<Object, Object[], T> invoke) {
        this.invoke = invoke;
    }


    /**
     * Links a fixed-arity method or constructor, adapting its signature only once.
     * @param owner the declaring class
     * @param handle the raw, unbound handle
     * @param hasReceiver whether the first argument is an instance receiver
     * @param <T> the result type
     * @return the linked processor
     */
    public static <T> MethodProcessor<T> link(Class<?> owner, MethodHandle handle, boolean hasReceiver) {
        MethodHandle fixed = handle.asFixedArity();
        int count = fixed.type().parameterCount() - (hasReceiver ? 1 : 0);
        if (count == 0) return new NoArgs<>(fixed, hasReceiver, owner);
        if (count == 1) return Unary.create(fixed, hasReceiver, owner);
        if (count == 2) return new Binary<>(fixed, hasReceiver);

        MethodHandle spread = fixed.asSpreader(Object[].class, count);
        if (!hasReceiver) spread = MethodHandles.dropArguments(spread, 0, Object.class);
        MethodHandle arrayCall = spread.asType(MethodType.methodType(Object.class, Object.class, Object[].class));
        return new MethodProcessor<>((target, args) -> call(arrayCall, target, args));
    }

    @SuppressWarnings("unchecked")
    private static <T> T call(MethodHandle handle, Object target, Object[] args) {
        try {
            return (T) handle.invokeExact(target, args);
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * @param target the receiver, or null for a static member
     * @param args the invocation arguments
     * @return the invocation result
     */
    public T invoke(Object target, Object... args) {
        return this.invoke.apply(target, args);
    }

    /**
     * @param target the receiver
     * @return the result of a no-argument invocation
     */
    public T invokeZero(Object target) {
        return this.invoke(target, EMPTY);
    }

    /**
     * @param target the receiver
     * @param argument the argument
     * @return the invocation result
     */
    public T invokeOne(Object target, Object argument) {
        return this.invoke(target, argument);
    }

    /**
     * @param target the receiver
     * @param first the first argument
     * @param second the second argument
     * @return the invocation result
     */
    public T invokeTwo(Object target, Object first, Object second) {
        return this.invoke(target, first, second);
    }

    @SuppressWarnings("unchecked")
    private abstract static class Fixed<T> extends MethodProcessor<T> {
        // Manually created reflectors can refer to the same executable. Do not generate a
        // new lambda class for every wrapper or pin application class loaders in a global map.
        private static final ClassValue<ConcurrentMap<Executable, Object>> LAMBDAS = new ClassValue<>() {
            @Override
            protected ConcurrentMap<Executable, Object> computeValue(Class<?> type) {
                return new ConcurrentHashMap<>();
            }
        };

        private final MethodHandle direct;

        Fixed(MethodHandle handle, boolean hasReceiver) {
            super(null); // Each arity implements its own array entry point.
            MethodHandle withTarget = hasReceiver ? handle : MethodHandles.dropArguments(handle, 0, Object.class);
            this.direct = withTarget.asType(withTarget.type().generic());
        }

        // A direct SAM exposes both the call and any boxing to the caller's JIT.
        // Only spin one for same-module lookups with full privileges. Never capture a receiver.
        static Object linkLambda(Class<?> owner, MethodHandle handle) {
            MethodType type = handle.type();
            if (type.returnType() == void.class || owner.isSynthetic()
                    || owner.getName().contains("/") || owner.getModule() != MethodProcessor.class.getModule()) return null;
            try {
                MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
                Executable member = lookup.revealDirect(handle).reflectAs(Executable.class, lookup);
                if (member.getDeclaringClass() != owner) return null;
                // The generated class must be able to name every reference type it casts to.
                for (Class<?> parameter : type.parameterArray()) {
                    if (!parameter.isPrimitive()) lookup.accessClass(parameter);
                }
                if (!type.returnType().isPrimitive()) lookup.accessClass(type.returnType());
                return LAMBDAS.get(owner).computeIfAbsent(member, ignored -> makeLambda(lookup, handle));
            } catch (IllegalAccessException | IllegalArgumentException e) {
                return null;
            }
        }

        private static Object makeLambda(MethodHandles.Lookup lookup, MethodHandle handle) {
            int count = handle.type().parameterCount();
            Class<?> sam = count == 0 ? Supplier.class : count == 1 ? Function.class : BiFunction.class;
            try {
                MethodHandle factory = LambdaMetafactory.metafactory(lookup, count == 0 ? "get" : "apply",
                        MethodType.methodType(sam), MethodType.genericMethodType(count), handle, handle.type().wrap()).getTarget();
                return factory.invoke();
            } catch (LambdaConversionException | LinkageError e) {
                return null;
            } catch (Throwable e) {
                if (e instanceof Error) throw (Error) e;
                throw new IllegalStateException(e);
            }
        }

        @Override
        public abstract T invoke(Object target, Object... args);

        // Preserve asSpreader's null and length checks, including the wrapped cause.
        static void checkLength(Object[] args, int arity) {
            if (args == null) {
                if (arity == 0) return;
                throw new RuntimeException(new NullPointerException("null array reference"));
            }
            if (args.length != arity) {
                throw new RuntimeException(new IllegalArgumentException("array is not of length " + arity));
            }
        }

        @Override
        public T invokeZero(Object target) {
            try {
                return (T) direct.invokeExact(target);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public T invokeOne(Object target, Object argument) {
            try {
                return (T) direct.invokeExact(target, argument);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public T invokeTwo(Object target, Object first, Object second) {
            try {
                return (T) direct.invokeExact(target, first, second);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }
    }

    private static final class NoArgs<T> extends Fixed<T> {
        private final Function<Object, T> call;

        @SuppressWarnings("unchecked")
        NoArgs(MethodHandle handle, boolean hasReceiver, Class<?> owner) {
            super(handle, hasReceiver);
            Object lambda = linkLambda(owner, handle);
            this.call = lambda == null ? null : hasReceiver
                    ? (Function<Object, T>) lambda : ignored -> ((Supplier<T>) lambda).get();
        }

        @Override
        public T invoke(Object target, Object... args) {
            checkLength(args, 0);
            return invokeZero(target);
        }

        @Override
        public T invokeZero(Object target) {
            if (call == null) return super.invokeZero(target);
            try {
                return call.apply(target);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }
    }

    private static class Unary<T> extends Fixed<T> {
        private final BiFunction<Object, Object, T> instanceCall;
        private final Function<Object, T> staticCall;

        @SuppressWarnings("unchecked")
        Unary(MethodHandle handle, boolean hasReceiver, Object lambda) {
            super(handle, hasReceiver);
            this.instanceCall = hasReceiver ? (BiFunction<Object, Object, T>) lambda : null;
            this.staticCall = hasReceiver ? null : (Function<Object, T>) lambda;
        }

        // Only these five primitive types accept widening. Use a constant guard so the
        // JIT can eliminate the redundant wrapper cast inside the generated SAM.
        static <T> Unary<T> create(MethodHandle handle, boolean hasReceiver, Class<?> owner) {
            Object lambda = linkLambda(owner, handle);
            if (lambda == null) return new Unary<>(handle, hasReceiver, null) {
                @Override boolean accepts(Object value) { return false; }
            };
            Class<?> type = handle.type().parameterType(hasReceiver ? 1 : 0);
            if (type == int.class) return new Unary<>(handle, hasReceiver, lambda) {
                @Override boolean accepts(Object value) { return value instanceof Integer; }
            };
            if (type == long.class) return new Unary<>(handle, hasReceiver, lambda) {
                @Override boolean accepts(Object value) { return value instanceof Long; }
            };
            if (type == double.class) return new Unary<>(handle, hasReceiver, lambda) {
                @Override boolean accepts(Object value) { return value instanceof Double; }
            };
            if (type == float.class) return new Unary<>(handle, hasReceiver, lambda) {
                @Override boolean accepts(Object value) { return value instanceof Float; }
            };
            if (type == short.class) return new Unary<>(handle, hasReceiver, lambda) {
                @Override boolean accepts(Object value) { return value instanceof Short; }
            };
            return new Unary<>(handle, hasReceiver, lambda);
        }

        boolean accepts(Object value) { return true; }

        @Override
        public T invoke(Object target, Object... args) {
            checkLength(args, 1);
            return invokeOne(target, args[0]);
        }

        @Override
        public T invokeOne(Object target, Object argument) {
            // A SAM casts to the exact wrapper. Keep the handle for primitive widening.
            if (!accepts(argument)) return super.invokeOne(target, argument);
            try {
                return staticCall != null ? staticCall.apply(argument) : instanceCall.apply(target, argument);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }
    }

    private static final class Binary<T> extends Fixed<T> {
        Binary(MethodHandle handle, boolean hasReceiver) {
            super(handle, hasReceiver);
        }

        @Override
        public T invoke(Object target, Object... args) {
            checkLength(args, 2);
            return invokeTwo(target, args[0], args[1]);
        }
    }
}
