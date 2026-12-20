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
    private static final MethodHandle CLASS_DATA = classDataReader();

    static Object link(Field field, MethodHandle getter, MethodHandle setter) {
        if (TEMPLATE == null) return null;
        return CACHE.get(field.getDeclaringClass()).computeIfAbsent(field,
                ignored -> define(getter, setter));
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

    private static MethodHandle classDataReader() {
        if (DEFINE_HIDDEN == null) return null;
        try {
            return MethodHandles.lookup().findStatic(MethodHandles.class, "classData",
                    MethodType.methodType(Object.class, MethodHandles.Lookup.class, String.class, Class.class));
        } catch (ReflectiveOperationException | SecurityException e) {
            return null;
        }
    }

    private static Object define(MethodHandle getter, MethodHandle setter) {
        // Class initialization is synchronous. Return the instance through the same
        // bootstrap data instead of looking up and invoking a constructor per field.
        Object[] data = {getter, setter, null};
        try {
            if (CLASS_DATA != null) {
                DEFINE_HIDDEN.invoke(MethodHandles.lookup(), TEMPLATE, (Object) data, true);
            } else {
                new Loader(data).initialize();
            }
            return data[2];
        } catch (Throwable e) {
            if (e instanceof Error && !(e instanceof LinkageError)) throw (Error) e;
            return null;
        }
    }

    // Older JVMs need an isolated namespace to reuse the template's name. The loader
    // has no application parent and can be collected with the declaring class's cache.
    private static final class Loader extends ClassLoader implements Supplier<Object[]> {
        private final Object[] data;

        Loader(Object[] data) {
            super(null);
            this.data = data;
        }

        void initialize() throws ClassNotFoundException {
            Class<?> type = defineClass(null, TEMPLATE, 0, TEMPLATE.length);
            Class.forName(type.getName(), true, this);
        }

        @Override
        public Object[] get() {
            return data;
        }
    }

    // Only hidden copies share a runtime package with FieldAccess.
    static Object[] classData(MethodHandles.Lookup lookup) throws Throwable {
        return (Object[]) CLASS_DATA.invoke(lookup, "_", Object[].class);
    }
    public static final class Accessor implements Function<Object, Object>, BiConsumer<Object, Object> {
        private static final MethodHandle GET;
        private static final MethodHandle SET;

        static {
            Object[] data = bootstrap();
            GET = (MethodHandle) data[0];
            SET = (MethodHandle) data[1];
            data[2] = new Accessor();
        }

        @SneakyThrows
        private static Object[] bootstrap() {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            if (lookup.lookupClass().getName().contains("/")) return FieldAccess.classData(lookup);
            ClassLoader loader = Accessor.class.getClassLoader();
            // A classpath scanner can initialize the original, unspecialized template.
            return loader instanceof Supplier<?> ? (Object[]) ((Supplier<?>) loader).get() : new Object[3];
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
