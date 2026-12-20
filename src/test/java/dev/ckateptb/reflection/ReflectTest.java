package dev.ckateptb.reflection;

import dev.ckateptb.reflection.constructor.ReflectConstructor;
import dev.ckateptb.reflection.field.ContextField;
import dev.ckateptb.reflection.field.IReflectField;
import dev.ckateptb.reflection.method.ContextMethod;
import dev.ckateptb.reflection.method.ReflectMethod;
import dev.ckateptb.reflection.type.ContextClass;
import dev.ckateptb.reflection.type.IReflectClass;
import dev.ckateptb.reflection.type.ReflectClass;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReflectTest {
    @Test
    void resolvesClassesAndFieldsByNameAndAssignableFieldType() {
        var type = Reflect.on(Sample.class.getName());
        assertSame(Sample.class, type.getType());
        assertSame(int.class, type.getFieldWithName("value").getType());
        assertEquals("name", type.getFirstFieldWithType(CharSequence.class).getName());
        assertTrue(type.getFieldsWithType(Integer.class).isEmpty());
        assertNull(Reflect.on((Object) null));
    }

    @Test
    void selectsOverloadsByExactParameterAndReturnTypes() {
        var sample = Reflect.on(new Sample(6));
        assertEquals(3, sample.getMethodsWithName("value").size());
        assertEquals(6, sample.getMethodWithNameAndParameters("value").invoke().getValue());
        assertEquals(8, sample.getMethodWithNameAndParameters("value", int.class).invoke(2).getValue());
        var prefixed = sample.getMethodWithNameAndParameters("value", Reflect.on(CharSequence.class));
        assertEquals("#6", prefixed.invoke("#").getValue());
        assertEquals("@6", sample.getMethodWithNameAndParameters("value", CharSequence.class).invoke("@").getValue());
        assertEquals(9, sample.getMethodWithNameAndParameters("value", new Class<?>[]{int.class}).invoke(3).getValue());
        assertThrows(NoSuchElementException.class, () -> sample.getMethodWithNameAndParameters("value", Integer.class));
        assertTrue(sample.findMethodWithNameAndParameters("value", String.class).isEmpty());
        assertTrue(sample.findMethodWithNameAndParameters("value", Integer.class).isEmpty());
        assertEquals("scale", sample.getFirstMethodWithReturnType(long.class).getName());
        assertTrue(sample.getMethodsWithReturnType(CharSequence.class).isEmpty());
    }

    @Test
    void findsInterfaceDefaultMethodBySignatureAndParameterNames() {
        var sample = Reflect.on(new Sample());
        var format = sample.getMethodWithNameAndParameters("format", String.class, int.class);
        assertTrue(sample.findMethodWithNameAndParameters("format", int.class, String.class).isEmpty());
        assertEquals("x=7", format.invoke("x", 7).getValue());

        // Parameter names may be compiler-generated when built without -parameters.
        var names = format.getParameters().stream().map(p -> p.getName()).toArray(String[]::new);
        assertEquals(format.getRaw(), sample.getMethodWithNameAndParameters("format", names).getRaw());
    }

    @Test
    void distinguishesMissingClassesAndMembersFromFailedInvocations() {
        var type = Reflect.on(Sample.class);
        assertThrows(ClassNotFoundException.class, () -> Reflect.on(Sample.class.getName() + "$Missing"));
        assertTrue(type.findFieldWithName("missing").isEmpty());
        assertThrows(NoSuchElementException.class, () -> type.getFieldWithName("missing"));
        assertTrue(type.findMethodWithNameAndParameters("missing").isEmpty());
        assertThrows(NoSuchElementException.class, () -> type.getMethodWithNameAndParameters("missing"));
        assertTrue(type.findConstructorWithParameters(Integer.class).isEmpty());
        assertThrows(NoSuchElementException.class, () -> type.getConstructorWithParameters(Integer.class));
        assertTrue(type.findConstructorWithParameters(String.class).isEmpty()); // Only declared by Named.
        assertTrue(Reflect.on(Text.class).findDefaultConstructor().isEmpty());
    }

    @Test
    void memberAndParameterCollectionsAreUnmodifiable() {
        for (var owner : List.of(Reflect.on(Sample.class), Reflect.on(new Sample()))) {
            assertThrows(UnsupportedOperationException.class, owner.getFields()::clear);
            assertThrows(UnsupportedOperationException.class, owner.getMethods()::clear);
            assertThrows(UnsupportedOperationException.class, owner.getMethodsWithName("value")::clear);
            assertThrows(UnsupportedOperationException.class, owner.getConstructors()::clear);
            var method = owner.getMethodWithNameAndParameters("value", int.class);
            var constructor = owner.getConstructorWithParameters(int.class);
            assertThrows(UnsupportedOperationException.class, method.getParameters()::clear);
            assertThrows(UnsupportedOperationException.class, constructor.getParameters()::clear);
        }
    }

    @Test
    void invokesPrivateConstructorsAndBindsTheNewInstance() {
        var type = Reflect.on(Sample.class);
        assertEquals(1, type.getDefaultConstructor().invoke().getValue().value);
        assertEquals(4, type.getConstructorWithParameters(int.class).invoke(4).getValue().value);
        var constructor = type.getConstructorWithParameters(String.class, int.class);
        var names = constructor.getParameters().stream().map(p -> p.getName()).toArray(String[]::new);
        assertEquals(constructor.getRaw(), type.getConstructorWithParameters(names).getRaw());
        var created = constructor.invoke("item", 9);
        assertEquals("item", created.getFieldWithName("name").getValue());
        assertEquals(9, created.getValue().value);
    }

    @Test
    void inheritedPrivateMembersSupportNullArgumentsAndNullAndVoidResults() {
        var sample = Reflect.on(new Sample());
        var name = sample.<String>getFieldWithName("name");
        var read = sample.getMethodWithNameAndParameters("name");
        var rename = sample.getMethodWithNameAndParameters("rename", String.class);
        name.setValue("changed");
        assertEquals("changed", read.invoke().getValue());
        assertNull(rename.invoke((Object) null));
        assertNull(name.getValue());
        assertNull(read.invoke());
    }

    @Test
    void rebindingDoesNotRedirectPreviouslyResolvedFieldsOrMethods() {
        var first = Reflect.on(new Sample(2));
        var value = first.<Integer>getFieldWithName("value");
        var read = first.getMethodWithNameAndParameters("value");
        var second = first.setValue(new Sample(9));
        var otherValue = second.<Integer>getFieldWithName("value");
        var otherRead = second.getMethodWithNameAndParameters("value");

        value.setValue(3).updateValue(n -> n * 2);
        assertEquals(6, first.getValue().value);
        assertEquals(9, otherValue.getValue());
        otherValue.setValue(11);
        assertEquals(11, otherRead.invoke().getValue());
        assertEquals(6, read.invoke().getValue());
        assertNull(Reflect.on(Sample.class).getValue());
    }

    @Test
    void staticMembersWorkWithAndWithoutAnInstance() {
        var type = Reflect.on(Sample.class);
        var bound = Reflect.on(new Sample());
        int original = Sample.shared;
        try {
            var shared = type.<Integer>getFieldWithName("shared");
            shared.setValue(12);
            assertEquals(12, bound.getMethodWithNameAndParameters("shared").invoke().getValue());
            assertNull(type.getMethodWithNameAndParameters("shared", int.class).invoke(7));
            assertEquals(7, shared.getValue());
            assertEquals(7, bound.getFieldWithName("shared").getValue());
        } finally {
            Sample.shared = original;
        }
        var scale = type.getMethodWithNameAndParameters("scale", int.class, long.class, int.class);
        assertEquals(13L, scale.invoke(3, 4, 1).getValue());
    }

    @Test
    void varargsAreCollectedForStaticsAndConstructorsButFixedForBoundMethods() {
        var type = Reflect.on(Text.class);
        var join = type.getMethodWithNameAndParameters("join", String[].class);
        var constructor = type.getConstructorWithParameters(String[].class);
        var parts = new String[]{"c", "d"};
        assertEquals("", join.invoke().getValue());
        assertEquals("ab", join.invoke("a", "b").getValue());
        assertThrows(RuntimeException.class, () -> join.invoke((Object) parts));
        assertThrows(RuntimeException.class, () -> constructor.invoke((Object) parts));

        var text = constructor.invoke("a", "b");
        var append = text.getMethodWithNameAndParameters("append", String[].class);
        assertEquals("abcd", append.invoke((Object) parts).getValue());
        assertThrows(RuntimeException.class, () -> append.invoke("c", "d"));
    }

    @Test
    void invocationFailuresKeepTheOriginalCause() {
        var type = Reflect.on(Failure.class);
        var constructor = type.getConstructorWithParameters(Exception.class);
        var method = type.getMethodWithNameAndParameters("fail", Exception.class);
        var cause = new Exception("expected");
        assertSame(cause, assertThrows(RuntimeException.class, () -> constructor.invoke(cause)).getCause());
        assertSame(cause, assertThrows(RuntimeException.class, () -> method.invoke(cause)).getCause());
        Object[] args = {cause};
        assertSame(cause, assertThrows(RuntimeException.class, () -> constructor.invoke(args)).getCause());
        assertSame(cause, assertThrows(RuntimeException.class, () -> method.invoke(args)).getCause());
    }

    @Test
    void lookupKeysNeverRetainCallerArrays() {
        var type = Reflect.on(Sample.class);
        Class<?>[] params = {int.class};
        var method = type.getMethodWithNameAndParameters("value", params);
        var constructor = type.getConstructorWithParameters(params);
        params[0] = String.class;
        assertTrue(type.findMethodWithNameAndParameters("value", params).isEmpty());
        assertTrue(type.findConstructorWithParameters(params).isEmpty());
        assertSame(method, type.getMethodWithNameAndParameters("value", int.class));
        assertSame(constructor, type.getConstructorWithParameters(int.class));
    }

    @Test
    void fixedCallsRespectExistingVarargsOverrides() throws NoSuchMethodException {
        var method = new ReflectMethod<Integer>(Sample.class.getDeclaredMethod("value")) {
            @Override
            public IReflectClass<Integer> invoke(Object... args) {
                return Reflect.on(args.length);
            }
        };
        var constructor = new ReflectConstructor<Sample>(Sample.class.getDeclaredConstructor()) {
            @Override
            public IReflectClass<Sample> invoke(Object... args) {
                return Reflect.on(new Sample(args.length));
            }
        };
        assertEquals(0, method.invoke().getValue());
        assertEquals(1, method.invoke(42).getValue());
        assertEquals(2, method.invoke(42, 43).getValue());
        assertEquals(0, constructor.invoke().getValue().value);
        assertEquals(1, constructor.invoke(42).getValue().value);
        assertEquals(2, constructor.invoke(42, 43).getValue().value);
    }

    @Test
    void fluentCallsPreserveRuntimeResultTypesAndReceiverBindings() {
        var first = new Sample(7);
        var second = new Sample(23);
        var identity = Reflect.on(Calls.class).getMethodWithNameAndParameters("identity", Object.class);
        var result = identity.invoke(first);
        assertSame(first, result.getValue());
        assertSame(Sample.class, result.getType());
        assertEquals(7, result.getFieldWithName("value").getValue());
        assertEquals(25, identity.invoke(second).getMethodWithNameAndParameters("value", int.class).invoke(2).getValue());
        assertNull(identity.invoke((Object) null));
        var declared = Reflect.on(Named.class).setValue(first);
        assertSame(Named.class, declared.getType());
        assertTrue(declared.findFieldWithName("value").isEmpty());
        assertSame(Named.class, declared.setValue(null).getType());
    }

    @Test
    void fluentInvocationsSupportWideningAndCallerSuppliedArgumentArrays() {
        var constructor = Reflect.on(Calls.class).getConstructorWithParameters(long.class);
        var created = constructor.invoke(1234);
        var value = created.getFieldWithName("value");
        assertEquals(1234L, value.getValue());
        value.setValue(2048);
        assertEquals(2048L, value.getValue());
        var add = created.getMethodWithNameAndParameters("add", long.class);
        assertEquals(2051L, add.invoke(3).getValue());
        assertEquals(2052L, add.invoke(new Object[]{4L}).getValue());
        assertEquals(2053L, add.invoke(5L).getValue());
        assertThrows(RuntimeException.class, () -> add.invoke());
        assertThrows(RuntimeException.class, () -> add.invoke(1L, 2L));
        assertThrows(RuntimeException.class, () -> add.invoke((Object) null));
        var pair = created.getMethodWithNameAndParameters("pair", long.class, long.class);
        assertEquals(2054L, pair.invoke(2, 4L).getValue());
        assertEquals(2056L, pair.invoke(new Object[]{3L, 5L}).getValue());
        assertEquals(5L, constructor.invoke(new Object[]{5}).getValue().value);
    }

    @Test
    void unaryAdaptersAcceptExactWrappersAndOnlyValidPrimitiveWidening() {
        var type = Reflect.on(Calls.class);
        var small = type.getMethodWithNameAndParameters("echo", short.class);
        var ratio = type.getMethodWithNameAndParameters("echo", float.class);
        var measure = type.getMethodWithNameAndParameters("echo", double.class);
        assertEquals((short) 42, small.invoke((byte) 42).getValue());
        assertEquals((short) 7, small.invoke(new Object[]{(short) 7}).getValue());
        assertEquals(65f, ratio.invoke('A').getValue());
        assertEquals(1.5f, ratio.invoke(1.5f).getValue());
        assertEquals(1.5d, measure.invoke(new Object[]{1.5f}).getValue());
        assertEquals(2.5d, measure.invoke(2.5d).getValue());
        assertEquals(ClassCastException.class,
                assertThrows(RuntimeException.class, () -> small.invoke(42)).getCause().getClass());
        var exactOnly = Map.<Class<?>, Object>of(boolean.class, true, byte.class, (byte) 1, char.class, 'a');
        exactOnly.forEach((primitive, value) -> {
            var echo = type.getMethodWithNameAndParameters("echo", primitive);
            assertEquals(value, echo.invoke(value).getValue());
            assertEquals(ClassCastException.class,
                    assertThrows(RuntimeException.class, () -> echo.invoke(42)).getCause().getClass());
            assertEquals(NullPointerException.class,
                    assertThrows(RuntimeException.class, () -> echo.invoke((Object) null)).getCause().getClass());
        });
    }

    @Test
    void argumentArraysRespectArityAndAreReadOnEveryCall() {
        var sample = Reflect.on(new Sample(41));
        var read = sample.getMethodWithNameAndParameters("value");
        var add = sample.getMethodWithNameAndParameters("value", int.class);
        assertEquals(41, read.invoke(new Object[0]).getValue());
        assertEquals(41, read.invoke((Object[]) null).getValue());
        Object[] args = {1};
        assertEquals(42, add.invoke(args).getValue());
        args[0] = (short) 2;
        assertEquals(43, add.invoke(args).getValue());
        assertEquals(IllegalArgumentException.class,
                assertThrows(RuntimeException.class, () -> read.invoke(args)).getCause().getClass());
        assertEquals(IllegalArgumentException.class,
                assertThrows(RuntimeException.class, () -> add.invoke(new Object[0])).getCause().getClass());
        assertEquals(NullPointerException.class,
                assertThrows(RuntimeException.class, () -> add.invoke((Object[]) null)).getCause().getClass());
    }

    @Test
    void argumentArraysAreValidatedBeforeCallingConstructorsAndBinaryMethods() {
        var type = Reflect.on(Sample.class);
        var empty = type.getDefaultConstructor();
        var single = type.getConstructorWithParameters(int.class);
        var pair = Reflect.on(new Calls(10)).getMethodWithNameAndParameters("pair", long.class, long.class);
        assertEquals(1, empty.invoke((Object[]) null).getValue().value);
        assertEquals(42, single.invoke(new Object[]{(short) 42}).getValue().value);
        assertEquals(13L, pair.invoke(new Object[]{1, 2L}).getValue());
        assertEquals(IllegalArgumentException.class,
                assertThrows(RuntimeException.class, () -> empty.invoke(new Object[]{1})).getCause().getClass());
        assertEquals(NullPointerException.class,
                assertThrows(RuntimeException.class, () -> single.invoke((Object[]) null)).getCause().getClass());
        assertEquals(IllegalArgumentException.class,
                assertThrows(RuntimeException.class, () -> pair.invoke(new Object[]{1})).getCause().getClass());
        assertEquals(IllegalArgumentException.class,
                assertThrows(RuntimeException.class, () -> pair.invoke(new Object[]{1, 2, 3})).getCause().getClass());
        assertEquals(NullPointerException.class,
                assertThrows(RuntimeException.class, () -> pair.invoke((Object[]) null)).getCause().getClass());
    }

    @Test
    void fluentFieldsPreserveAllPrimitiveTypesAndReferenceIdentity() {
        var instance = Reflect.on(new Calls(0));
        Object[] values = {true, (byte) 12, (short) 1000, 'z', 1234, 2345L, 12.5f, 123.25d};
        String[] names = {"flag", "small", "medium", "letter", "number", "value", "ratio", "measure"};
        for (int i = 0; i < names.length; i++) {
            var field = instance.getFieldWithName(names[i]);
            assertEquals(values[i], field.setValue(values[i]).getValue());
        }
        var ref = instance.getFieldWithName("ref");
        assertSame(values[4], ref.setValue(values[4]).getValue());
        assertNull(ref.setValue(null).getValue());
    }

    @Test
    void hotFieldAccessPreservesWideningIdentityAndReadOnlySemantics() {
        var first = Reflect.on(new Calls(1));
        var second = Reflect.on(new Calls(2));
        var number = first.getFieldWithName("value");
        var ref = first.getFieldWithName("ref");
        var other = second.getFieldWithName("value");
        var text = Reflect.on(new Text("constant")).getFieldWithName("text");
        Object marker = new Object();
        for (int i = 0; i < 1024; i++) {
            assertEquals((long) i, number.setValue(i).getValue());
            assertSame(marker, ref.setValue(marker).getValue());
            assertEquals("constant", text.getValue());
        }
        assertEquals(2L, other.getValue());
        assertEquals(42L, other.setValue((byte) 42).getValue());
        assertEquals(1023L, number.getValue());
        assertNull(ref.setValue(null).getValue());
        assertThrows(NullPointerException.class, () -> number.setValue(null));
        assertThrows(ClassCastException.class, () -> number.setValue(2.5));
        assertThrows(UnsupportedOperationException.class, () -> text.setValue("changed"));
    }

    @Test
    void hotStaticAndInstanceFieldsWithTheSameTypeStayIndependent() {
        var instance = new Sample(7);
        var value = Reflect.on(instance).<Integer>getFieldWithName("value");
        var shared = Reflect.on(Sample.class).<Integer>getFieldWithName("shared");
        int original = Sample.shared;
        try {
            for (int i = 1; i <= 1024; i++) {
                shared.setValue(-i);
                value.setValue(i);
                assertEquals(i, instance.value);
                assertEquals(-i, Sample.shared);
            }
            assertEquals(-1024, Reflect.on(instance).getFieldWithName("shared").getValue());
            assertEquals(1024, value.getValue());
        } finally {
            Sample.shared = original;
        }
    }

    @Test
    void customOwnersResolveTheirReceiverAtAccessTime() {
        var owner = new ContextClass<Sample>(new ReflectClass<>(Sample.class), new Sample(1)) {
            Sample current = new Sample(2);

            @Override
            public Sample getValue() { return current; }
        };
        var type = Reflect.on(Sample.class);
        var field = ContextField.bind(type.<Integer>getFieldWithName("value"), owner);
        var method = ContextMethod.bind(type.getMethodWithNameAndParameters("value"), owner);
        assertEquals(2, field.getValue());
        assertEquals(2, method.invoke().getValue());
        owner.current = new Sample(9);
        assertEquals(9, field.getValue());
        field.setValue(10);
        assertEquals(10, method.invoke().getValue());
    }

    @Test
    void indexHandlesHashCollisionsAndNonInternedNames() {
        var context = Reflect.on(new Collisions());
        for (String name : List.of("Aa", "BB")) {
            String key = new String(name);
            assertEquals(name, context.getFieldWithName(key).getValue());
            assertEquals(name, context.getMethodWithNameAndParameters(key).invoke().getValue());
        }
        assertTrue(context.findFieldWithName(null).isEmpty());
        assertTrue(context.findMethodWithNameAndParameters(null).isEmpty());
        assertThrows(NoSuchElementException.class, () -> context.getMethodWithNameAndParameters("onlyUnary"));
    }

    @Test
    void exactHandlesUseExplicitReceiversAndPrimitiveSignatures() throws Throwable {
        var type = Reflect.on(Sample.class);
        var constructor = type.getConstructorWithParameters(int.class).unreflect();
        Sample target = (Sample) constructor.invokeExact(31);
        var other = Reflect.on(new Sample(42));
        var field = other.getFieldWithName("value").unreflect();
        var method = other.getMethodWithNameAndParameters("value", int.class).unreflect();
        assertEquals(31, (int) field.get(target));
        field.set(target, 51);
        assertEquals(53, (int) method.invokeExact(target, 2));
        assertEquals(42, other.getValue().value);
        var scale = type.getMethodWithNameAndParameters("scale", int.class, long.class, int.class).unreflect();
        assertEquals(23L, (long) scale.invokeExact(4, 5L, 3));
        var shared = type.getFieldWithName("shared").unreflect();
        assertEquals(Sample.shared, (int) shared.get());
    }

    @Test
    void publicJdkMembersWorkWithoutOpeningModules() throws Throwable {
        var type = Reflect.on(String.class);
        var length = type.setValue("abc").getMethodWithNameAndParameters("length");
        assertEquals(3, length.invoke().getValue());
        assertEquals(5, (int) length.unreflect().invokeExact("abcde"));
        var constructor = type.getDefaultConstructor();
        assertEquals("", constructor.invoke().getValue());
        assertEquals("", (String) constructor.unreflect().invokeExact());
        var max = Reflect.on(Integer.class).getFieldWithName("MAX_VALUE");
        assertEquals(Integer.MAX_VALUE, max.getValue());
        assertEquals(Integer.MAX_VALUE, (int) max.unreflect().get());
    }

    @Test
    void readOnlyFieldsRemainReadableButRejectWrites() {
        var field = Reflect.on(new Text("a")).<String>getFieldWithName("text");
        assertEquals("a", field.getValue());
        assertThrows(UnsupportedOperationException.class, () -> field.setValue("b"));
    }

    @Test
    @Timeout(5)
    void staticInitializerCanReadItsOwnFieldThroughAnotherContext() {
        var field = Reflect.on(SelfInitializing.class).getFieldWithName("value");
        assertEquals(17, field.getValue());
        assertEquals(17, SelfInitializing.duringInitialization);
    }

    @Test
    void indexedLookupsDoNotBypassCustomMemberFilters() {
        var filtered = new ReflectClass<Sample>(Sample.class) {
            @Override
            public Collection<IReflectField<?>> getFieldsByFilter(Predicate<IReflectField<?>> filter) {
                return super.getFieldsByFilter(filter.and(field -> !field.getName().equals("value")));
            }
        };
        assertTrue(filtered.findFieldWithName("value").isEmpty());
        assertTrue(filtered.getFields().stream().noneMatch(field -> field.getName().equals("value")));
        assertTrue(filtered.setValue(new Sample()).findFieldWithName("value").isEmpty());
        assertThrows(NoSuchElementException.class, () -> filtered.getFieldWithName("value"));
        assertThrows(NoSuchElementException.class, () -> filtered.setValue(new Sample()).getFieldWithName("value"));
    }

    @Test
    @Timeout(15)
    void concurrentFirstLookupsKeepReceiversSeparate() throws Exception {
        int workers = 8;
        var barrier = new CyclicBarrier(workers);
        var pool = Executors.newFixedThreadPool(workers);
        var completed = new ExecutorCompletionService<Void>(pool);
        try {
            for (int i = 1; i <= workers; i++) {
                int id = i;
                completed.submit(() -> {
                    barrier.await();
                    var instance = Reflect.on(Cold.class).getConstructorWithParameters(int.class).invoke(id);
                    var field = instance.<Integer>getFieldWithName("id");
                    var read = instance.getMethodWithNameAndParameters("read");
                    barrier.await();
                    assertEquals(id, field.getValue());
                    for (int n = 0; n < 512; n++) {
                        field.setValue(n + id);
                        assertEquals(n + id, field.getValue());
                    }
                    field.setValue(-id);
                    assertEquals(-id, read.invoke().getValue());
                    assertEquals(-id, instance.getValue().id);
                    return null;
                });
            }
            for (int i = 0; i < workers; i++) {
                completed.take().get();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private interface Formatter {
        default String format(String name, int value) { return name + "=" + value; }
    }

    private static class Named {
        private String name;

        private Named(String name) { this.name = name; }
        private String name() { return name; }
        private void rename(String name) { this.name = name; }
    }

    private static final class Sample extends Named implements Formatter {
        private static volatile int shared;
        private int value;

        private Sample() { this(1); }
        private Sample(int value) { this("sample", value); }
        private Sample(String name, int value) {
            super(name);
            this.value = value;
        }

        private int value() { return value; }
        private int value(int offset) { return value + offset; }
        private String value(CharSequence prefix) { return prefix.toString() + value; }
        private static int shared() { return shared; }
        private static void shared(int value) { shared = value; }
        private static long scale(int value, long factor, int offset) { return value * factor + offset; }
    }

    private static final class Text {
        private final String text;

        private Text(String... parts) { text = join(parts); }
        private static String join(String... parts) { return String.join("", parts); }
        private String append(String... parts) { return text + join(parts); }
    }

    private static final class Failure {
        private Failure(Exception cause) throws Exception { throw cause; }
        private static void fail(Exception cause) throws Exception { throw cause; }
    }

    private static final class Calls {
        private boolean flag;
        private byte small;
        private short medium;
        private char letter;
        private int number;
        private long value;
        private float ratio;
        private double measure;
        private Object ref;

        private Calls(long value) { this.value = value; }
        private long add(long offset) { return value + offset; }
        private long pair(long a, long b) { return value + a + b; }
        private static Object identity(Object value) { return value; }
        private static short echo(short value) { return value; }
        private static float echo(float value) { return value; }
        private static double echo(double value) { return value; }
        private static boolean echo(boolean value) { return value; }
        private static byte echo(byte value) { return value; }
        private static char echo(char value) { return value; }
    }

    private static final class Collisions {
        private String Aa = "Aa";
        private String BB = "BB";
        private String Aa() { return Aa; }
        private String BB() { return BB; }
        private String onlyUnary(String value) { return value; }
    }

    private static final class SelfInitializing {
        private static int value = 17;
        private static int duringInitialization = Reflect.on(new SelfInitializing()).<Integer>getFieldWithName("value").getValue();
    }

    private static final class Cold {
        private int id;

        private Cold(int id) { this.id = id; }
        private int read() { return id; }
    }
}
