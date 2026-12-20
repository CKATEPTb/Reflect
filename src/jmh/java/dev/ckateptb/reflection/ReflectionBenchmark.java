package dev.ckateptb.reflection;

import dev.ckateptb.reflection.constructor.IReflectConstructor;
import dev.ckateptb.reflection.field.IReflectField;
import dev.ckateptb.reflection.method.IReflectMethod;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 4, time = 500, timeUnit = TimeUnit.MILLISECONDS)
@Measurement(iterations = 5, time = 500, timeUnit = TimeUnit.MILLISECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms256m", "-Xmx256m"})
@State(Scope.Thread)
public class ReflectionBenchmark {
    public static class Sample {
        private int value;
        private Object tag = "sample";

        private Sample(int value) {
            this.value = value;
        }

        private int add(int delta) {
            return value + delta;
        }

        private Object tag() {
            return tag;
        }

        private static Object echo(Object object) {
            return object;
        }
    }

    // A separate best-case path for call sites with a stable, known Java signature.
    private static final class Exact {
        static final VarHandle VALUE;
        static final MethodHandle ADD, TAG, ECHO, CONSTRUCTOR;

        static {
            try {
                var type = Reflect.on(Sample.class);
                VALUE = type.getFieldWithName("value").unreflect();
                ADD = type.getMethodWithNameAndParameters("add", int.class).unreflect();
                TAG = type.getMethodWithNameAndParameters("tag").unreflect();
                ECHO = type.getMethodWithNameAndParameters("echo", Object.class).unreflect();
                CONSTRUCTOR = type.getConstructorWithParameters(int.class).unreflect();
            } catch (IllegalAccessException e) {
                throw new ExceptionInInitializerError(e);
            }
        }
    }

    private Sample target;
    private int input;
    private Object[] arguments;
    private Field jdkField;
    private Method jdkAdd;
    private Method jdkTag;
    private Method jdkEcho;
    private Constructor<Sample> jdkConstructor;
    private IReflectField<Integer> field;
    private IReflectMethod<Integer> add;
    private IReflectMethod<?> tag;
    private IReflectMethod<?> echo;
    private IReflectConstructor<Sample> constructor;

    @Setup
    public void setup() throws ReflectiveOperationException {
        // Use mutable state outside the Integer cache, not compile-time constants.
        target = new Sample(1024);
        input = 513;
        arguments = new Object[]{input};
        jdkField = Sample.class.getDeclaredField("value");
        jdkAdd = Sample.class.getDeclaredMethod("add", int.class);
        jdkTag = Sample.class.getDeclaredMethod("tag");
        jdkEcho = Sample.class.getDeclaredMethod("echo", Object.class);
        jdkConstructor = Sample.class.getDeclaredConstructor(int.class);
        jdkField.setAccessible(true);
        jdkAdd.setAccessible(true);
        jdkTag.setAccessible(true);
        jdkEcho.setAccessible(true);
        jdkConstructor.setAccessible(true);

        var context = Reflect.on(target);
        field = context.getFieldWithName("value");
        add = context.getMethodWithNameAndParameters("add", int.class).cast();
        tag = context.getMethodWithNameAndParameters("tag");
        echo = Reflect.on(Sample.class).getMethodWithNameAndParameters("echo", Object.class);
        constructor = context.getConstructorWithParameters(int.class);
    }

    @Benchmark
    public int readDirect() {
        return target.value;
    }

    @Benchmark
    public int readJdk() throws IllegalAccessException {
        return jdkField.getInt(target);
    }

    @Benchmark
    public int readReflect() {
        return field.getValue();
    }

    @Benchmark
    public void writeDirect() {
        target.value = ++input;
    }

    @Benchmark
    public void writeJdk() throws IllegalAccessException {
        jdkField.setInt(target, ++input);
    }

    @Benchmark
    public void writeReflect() {
        field.setValue(++input);
    }

    @Benchmark
    public int invokeDirect() {
        return target.add(input);
    }

    @Benchmark
    public int invokeJdk() throws ReflectiveOperationException {
        return (int) jdkAdd.invoke(target, input);
    }

    @Benchmark
    public int invokeReflect() {
        return add.invoke(input).getValue();
    }

    @Benchmark
    public int invokeArrayDirect() {
        return target.add((int) arguments[0]);
    }

    @Benchmark
    public int invokeArrayJdk() throws ReflectiveOperationException {
        return (int) jdkAdd.invoke(target, arguments);
    }

    @Benchmark
    public int invokeArrayReflect() {
        return add.invoke(arguments).getValue();
    }

    @Benchmark
    public Object noArgsDirect() {
        return target.tag();
    }

    @Benchmark
    public Object noArgsJdk() throws ReflectiveOperationException {
        return jdkTag.invoke(target);
    }

    @Benchmark
    public Object noArgsReflect() {
        return tag.invoke().getValue();
    }

    @Benchmark
    public Object staticDirect() {
        return Sample.echo(target);
    }

    @Benchmark
    public Object staticJdk() throws ReflectiveOperationException {
        return jdkEcho.invoke(null, target);
    }

    @Benchmark
    public Object staticReflect() {
        return echo.invoke(target).getValue();
    }

    @Benchmark
    public Sample constructDirect() {
        return new Sample(input);
    }

    @Benchmark
    public Sample constructJdk() throws ReflectiveOperationException {
        return jdkConstructor.newInstance(input);
    }

    @Benchmark
    public Sample constructReflect() {
        return constructor.invoke(input).getValue();
    }

    @Benchmark
    public Sample constructArrayDirect() {
        return new Sample((int) arguments[0]);
    }

    @Benchmark
    public Sample constructArrayJdk() throws ReflectiveOperationException {
        return jdkConstructor.newInstance(arguments);
    }

    @Benchmark
    public Sample constructArrayReflect() {
        return constructor.invoke(arguments).getValue();
    }

    @Benchmark
    public int readExact() {
        return (int) Exact.VALUE.get(target);
    }

    @Benchmark
    public void writeExact() {
        Exact.VALUE.set(target, ++input);
    }

    @Benchmark
    public int invokeExact() throws Throwable {
        return (int) Exact.ADD.invokeExact(target, input);
    }

    @Benchmark
    public Object noArgsExact() throws Throwable {
        return Exact.TAG.invokeExact(target);
    }

    @Benchmark
    public Object staticExact() throws Throwable {
        return Exact.ECHO.invokeExact((Object) target);
    }

    @Benchmark
    public Sample constructExact() throws Throwable {
        return (Sample) Exact.CONSTRUCTOR.invokeExact(input);
    }

    @Benchmark
    public Field lookupFieldJdk() throws NoSuchFieldException {
        return Sample.class.getDeclaredField("value");
    }

    @Benchmark
    public IReflectField<?> lookupFieldReflect() {
        return Reflect.on(Sample.class).getFieldWithName("value");
    }

    @Benchmark
    public Method lookupMethodJdk() throws NoSuchMethodException {
        return Sample.class.getDeclaredMethod("add", int.class);
    }

    @Benchmark
    public IReflectMethod<?> lookupMethodReflect() {
        return Reflect.on(Sample.class).getMethodWithNameAndParameters("add", int.class);
    }

    @Benchmark
    public Constructor<Sample> lookupConstructorJdk() throws NoSuchMethodException {
        return Sample.class.getDeclaredConstructor(int.class);
    }

    @Benchmark
    public IReflectConstructor<Sample> lookupConstructorReflect() {
        return Reflect.on(Sample.class).getConstructorWithParameters(int.class);
    }

    @Benchmark
    public int lookupAndReadJdk() throws ReflectiveOperationException {
        Field member = Sample.class.getDeclaredField("value");
        member.setAccessible(true);
        return member.getInt(target);
    }

    @Benchmark
    public int lookupAndReadReflect() {
        return Reflect.on(target).<Integer>getFieldWithName("value").getValue();
    }

    @Benchmark
    public void lookupAndWriteJdk() throws ReflectiveOperationException {
        Field member = Sample.class.getDeclaredField("value");
        member.setAccessible(true);
        member.setInt(target, ++input);
    }

    @Benchmark
    public void lookupAndWriteReflect() {
        Reflect.on(target).<Integer>getFieldWithName("value").setValue(++input);
    }

    @Benchmark
    public Sample lookupAndConstructJdk() throws ReflectiveOperationException {
        Constructor<Sample> member = Sample.class.getDeclaredConstructor(int.class);
        member.setAccessible(true);
        return member.newInstance(input);
    }

    @Benchmark
    public Sample lookupAndConstructReflect() {
        return Reflect.on(Sample.class).getConstructorWithParameters(int.class).invoke(input).getValue();
    }

    @Benchmark
    public Object lookupAndNoArgsJdk() throws ReflectiveOperationException {
        Method member = Sample.class.getDeclaredMethod("tag");
        member.setAccessible(true);
        return member.invoke(target);
    }

    @Benchmark
    public Object lookupAndNoArgsReflect() {
        return Reflect.on(target).getMethodWithNameAndParameters("tag").invoke().getValue();
    }

    @Benchmark
    public int lookupAndInvokeJdk() throws ReflectiveOperationException {
        Method member = Sample.class.getDeclaredMethod("add", int.class);
        member.setAccessible(true);
        return (int) member.invoke(target, input);
    }

    @Benchmark
    public int lookupAndInvokeReflect() {
        return Reflect.on(target).getMethodWithNameAndParameters("add", int.class)
                .invoke(input).<Integer>cast().getValue();
    }
}
