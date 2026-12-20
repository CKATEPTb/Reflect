package dev.ckateptb.reflection.processor;

import lombok.SneakyThrows;

import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * LambdaMetafactory cannot link field handles. Instead, give each hot field a copy of
 * the same compiled accessor so HotSpot can inline its static final handles. No target
 * object or application type is embedded in the class file.
 */
final class FieldAccess {
    private static final ClassValue<ConcurrentMap<Field, Object>> CACHE = new ClassValue<>() {
        @Override
        protected ConcurrentMap<Field, Object> computeValue(Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };
    private static final byte[] TEMPLATE = template();
    private static final MethodHandle DEFINE_HIDDEN = hiddenClassDefiner();

    static Object link(Field field, MethodHandle getter, MethodHandle setter) {
        if (TEMPLATE == null) return null;
        return CACHE.get(field.getDeclaringClass()).computeIfAbsent(field,
                ignored -> define(new MethodHandle[]{getter, setter}));
    }

    private static byte[] template() {
        String resource = "/" + Accessor.class.getName().replace('.', '/') + ".class";
        try (InputStream input = Accessor.class.getResourceAsStream(resource)) {
            return input == null ? null : input.readAllBytes();
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    // Resolve the Java 16 API dynamically to keep the library binary compatible with Java 11.
    private static MethodHandle hiddenClassDefiner() {
        try {
            Class<?> options = Class.forName("[Ljava.lang.invoke.MethodHandles$Lookup$ClassOption;");
            return MethodHandles.lookup().findVirtual(MethodHandles.Lookup.class, "defineHiddenClassWithClassData",
                    MethodType.methodType(MethodHandles.Lookup.class, byte[].class, Object.class, boolean.class, options));
        } catch (ReflectiveOperationException | SecurityException e) {
            return null;
        }
    }

    private static Object define(MethodHandle[] handles) {
        try {
            Class<?> type;
            if (DEFINE_HIDDEN != null) {
                MethodHandles.Lookup lookup = (MethodHandles.Lookup) DEFINE_HIDDEN.invoke(
                        MethodHandles.lookup(), TEMPLATE, (Object) handles, true);
                type = lookup.lookupClass();
            } else {
                type = new Loader(handles).define();
            }
            return type.getConstructor().newInstance();
        } catch (Throwable e) {
            if (e instanceof Error && !(e instanceof LinkageError)) throw (Error) e;
            return null;
        }
    }

    // Older JVMs need an isolated namespace to reuse the template's name. The loader
    // has no application parent and can be collected with the declaring class's cache.
    private static final class Loader extends ClassLoader implements Supplier<MethodHandle[]> {
        private final MethodHandle[] handles;

        Loader(MethodHandle[] handles) {
            super(null);
            this.handles = handles;
        }

        Class<?> define() {
            return defineClass(null, TEMPLATE, 0, TEMPLATE.length);
        }

        @Override
        public MethodHandle[] get() {
            return handles;
        }
    }

    // The isolated copy must only reference bootstrap classes.
    public static final class Accessor implements Function<Object, Object>, BiConsumer<Object, Object> {
        private static final MethodHandle GET;
        private static final MethodHandle SET;

        static {
            MethodHandle[] handles = handles();
            GET = handles[0];
            SET = handles[1];
        }

        @SneakyThrows
        private static MethodHandle[] handles() {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            if (!lookup.lookupClass().getName().contains("/")) {
                ClassLoader loader = Accessor.class.getClassLoader();
                // A classpath scanner can initialize the original, unspecialized template.
                return loader instanceof Supplier<?> ? (MethodHandle[]) ((Supplier<?>) loader).get() : new MethodHandle[2];
            }
            MethodHandle data = lookup.findStatic(MethodHandles.class, "classData",
                    MethodType.methodType(Object.class, MethodHandles.Lookup.class, String.class, Class.class));
            return (MethodHandle[]) data.invoke(lookup, "_", MethodHandle[].class);
        }

        @Override
        @SneakyThrows
        public Object apply(Object target) {
            return GET.invokeExact(target);
        }

        @Override
        @SneakyThrows
        public void accept(Object target, Object value) {
            SET.invokeExact(target, value);
        }
    }
}
