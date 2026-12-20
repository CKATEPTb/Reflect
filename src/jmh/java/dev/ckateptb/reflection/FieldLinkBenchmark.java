package dev.ckateptb.reflection;

import dev.ckateptb.reflection.field.IReflectField;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** First access and the transition to a specialized accessor, not steady-state throughput. */
@State(Scope.Thread)
@BenchmarkMode(Mode.SingleShotTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms256m", "-Xmx256m"})
@Warmup(iterations = 6)
@Measurement(iterations = 15)
public class FieldLinkBenchmark {
    public static final class Sample {
        private int value = 1024;
    }

    // Every shot needs a new ClassValue key. Loading the fixture and looking up the field
    // happen in setup, outside the timer; no library cache needs to be reset for the test.
    private static final class SampleLoader extends ClassLoader {
        Class<?> define(byte[] bytes) {
            return defineClass(null, bytes, 0, bytes.length);
        }
    }

    @Param({"0", "255"})
    public int priorReads;
    private byte[] sample;
    private IReflectField<Integer> field;

    @Setup(Level.Trial)
    public void loadTemplate() throws IOException {
        String resource = "/" + Sample.class.getName().replace('.', '/') + ".class";
        try (InputStream input = Sample.class.getResourceAsStream(resource)) {
            sample = Objects.requireNonNull(input).readAllBytes();
        }
    }

    @Setup(Level.Iteration)
    public void setup() throws ReflectiveOperationException {
        Object target = new SampleLoader().define(sample).getConstructor().newInstance();
        field = Reflect.on(target).getFieldWithName("value");
        for (int i = 0; i < priorReads; i++) field.getValue();
    }

    @Benchmark
    public int nextRead() {
        return field.getValue();
    }
}
