package dev.ckateptb.reflection.type;

import dev.ckateptb.reflection.Reflect;
import dev.ckateptb.reflection.constructor.IReflectConstructor;
import dev.ckateptb.reflection.constructor.ReflectConstructor;
import dev.ckateptb.reflection.field.IReflectField;
import dev.ckateptb.reflection.field.ReflectField;
import dev.ckateptb.reflection.flag.Flag;
import dev.ckateptb.reflection.flag.FlagTracker;
import dev.ckateptb.reflection.method.IReflectMethod;
import dev.ckateptb.reflection.method.ReflectMethod;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Concrete implementation of {@link IReflectClass}, providing cached
 * reflective access to fields, methods, and constructors of a class type {@code T}.
 *
 * @param <T> the type being reflected
 */
@RequiredArgsConstructor
public class ReflectClass<T> extends FlagTracker implements IReflectClass<T> {
    static final Class<?>[] NO_PARAMETERS = new Class<?>[0];
    /**
     * The underlying {@link Class} object reflected by this instance.
     */
    @Getter
    protected final Class<T> type;

    // Each flag publishes both the snapshot and its index. Neither is modified after publication.
    private List<IReflectField<?>> fields;
    private NameIndex<IReflectField<?>> fieldsByName;
    private List<IReflectMethod<?>> methods;
    private NameIndex<Overloads<IReflectMethod<?>>> methodsByName;
    private List<IReflectConstructor<T>> constructors;
    private Overloads<IReflectConstructor<T>> constructorsBySignature;

    private synchronized void cacheFields() {
        if (this.hasFlag(Flag.FIELDS_CACHED)) return;
        Map<Field, IReflectField<?>> members = new HashMap<>();
        for (Field field : this.type.getDeclaredFields()) {
            members.computeIfAbsent(field, ReflectField::new);
        }
        Class<? super T> superclass = this.type.getSuperclass();
        if (superclass != null) {
            Reflect.on(superclass).getFields().forEach(field -> members.computeIfAbsent(field.getRaw(), key -> field));
        }
        this.fields = List.copyOf(members.values());
        Map<String, IReflectField<?>> index = new HashMap<>();
        for (IReflectField<?> field : this.fields) {
            index.putIfAbsent(field.getName(), field);
        }
        this.fieldsByName = new NameIndex<>(index);
        this.addFlag(Flag.FIELDS_CACHED);
    }

    @Override
    public Collection<IReflectField<?>> getFields() {
        // Subclasses may implement a restricted view by overriding get*ByFilter.
        if (getClass() != ReflectClass.class) return IReflectClass.super.getFields();
        if (!this.hasFlag(Flag.FIELDS_CACHED)) this.cacheFields();
        return this.fields;
    }

    @Override
    public Collection<IReflectField<?>> getFieldsByFilter(Predicate<IReflectField<?>> filter) {
        if (!this.hasFlag(Flag.FIELDS_CACHED)) this.cacheFields();
        return this.fields.stream().filter(filter).collect(Collectors.toUnmodifiableList());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <R> Optional<IReflectField<R>> findFieldWithName(String name) {
        if (getClass() != ReflectClass.class) return IReflectClass.super.findFieldWithName(name);
        if (!this.hasFlag(Flag.FIELDS_CACHED)) this.cacheFields();
        return Optional.ofNullable((IReflectField<R>) this.fieldsByName.get(name));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <R> IReflectField<R> getFieldWithName(String name) {
        if (getClass() != ReflectClass.class) return IReflectClass.super.getFieldWithName(name);
        if (!this.hasFlag(Flag.FIELDS_CACHED)) this.cacheFields();
        IReflectField<?> field = this.fieldsByName.get(name);
        if (field == null) throw new NoSuchElementException("No value present");
        return (IReflectField<R>) field;
    }

    private synchronized void cacheMethods() {
        if (this.hasFlag(Flag.METHODS_CACHED)) return;
        Map<Method, IReflectMethod<?>> members = new HashMap<>();
        for (Method method : this.type.getDeclaredMethods()) {
            members.computeIfAbsent(method, ReflectMethod::new);
        }
        Class<? super T> superclass = this.type.getSuperclass();
        if (superclass != null) inheritMethods(members, superclass);
        for (Class<?> parent : this.type.getInterfaces()) {
            inheritMethods(members, parent);
        }
        this.methods = List.copyOf(members.values());
        Map<String, Overloads<IReflectMethod<?>>> index = new HashMap<>();
        // Overrides and bridge methods can share a signature. Match the first entry in getMethods().
        for (IReflectMethod<?> method : this.methods) {
            index.computeIfAbsent(method.getName(), key -> new Overloads<>())
                    .add(method.getRaw().getParameterTypes(), method);
        }
        this.methodsByName = new NameIndex<>(index);
        this.addFlag(Flag.METHODS_CACHED);
    }

    private static void inheritMethods(Map<Method, IReflectMethod<?>> members, Class<?> parent) {
        Reflect.on(parent).getMethods().forEach(method -> members.computeIfAbsent(method.getRaw(), key -> method));
    }

    @Override
    public Collection<IReflectMethod<?>> getMethods() {
        if (getClass() != ReflectClass.class) return IReflectClass.super.getMethods();
        if (!this.hasFlag(Flag.METHODS_CACHED)) this.cacheMethods();
        return this.methods;
    }

    @Override
    public Collection<IReflectMethod<?>> getMethodsByFilter(Predicate<IReflectMethod<?>> filter) {
        if (!this.hasFlag(Flag.METHODS_CACHED)) this.cacheMethods();
        return this.methods.stream().filter(filter).collect(Collectors.toUnmodifiableList());
    }

    @Override
    public Optional<IReflectMethod<?>> findMethodWithNameAndParameters(String name, Class<?>... params) {
        if (getClass() != ReflectClass.class) return IReflectClass.super.findMethodWithNameAndParameters(name, params);
        if (!this.hasFlag(Flag.METHODS_CACHED)) this.cacheMethods();
        Overloads<IReflectMethod<?>> methods = this.methodsByName.get(name);
        return Optional.ofNullable(methods == null ? null : methods.find(params));
    }

    @Override
    public IReflectMethod<?> getMethodWithNameAndParameters(String name) {
        if (getClass() != ReflectClass.class) return IReflectClass.super.getMethodWithNameAndParameters(name);
        Overloads<IReflectMethod<?>> methods = this.requireMethods(name);
        if (methods.zero == null) throw new NoSuchElementException("No value present");
        return methods.zero;
    }

    @Override
    public IReflectMethod<?> getMethodWithNameAndParameters(String name, Class<?> parameter) {
        if (getClass() != ReflectClass.class) return IReflectClass.super.getMethodWithNameAndParameters(name, parameter);
        return this.requireMethods(name).requireOne(parameter);
    }

    private Overloads<IReflectMethod<?>> requireMethods(String name) {
        if (!this.hasFlag(Flag.METHODS_CACHED)) this.cacheMethods();
        Overloads<IReflectMethod<?>> methods = this.methodsByName.get(name);
        if (methods == null) throw new NoSuchElementException("No value present");
        return methods;
    }

    @SuppressWarnings("unchecked")
    private synchronized void cacheConstructors() {
        if (this.hasFlag(Flag.CONSTRUCTORS_CACHED)) return;
        Map<Constructor<T>, IReflectConstructor<T>> members = new HashMap<>();
        for (Constructor<T> constructor : (Constructor<T>[]) this.type.getDeclaredConstructors()) {
            members.computeIfAbsent(constructor, ReflectConstructor::new);
        }
        this.constructors = List.copyOf(members.values());
        this.constructorsBySignature = new Overloads<>();
        for (IReflectConstructor<T> constructor : this.constructors) {
            this.constructorsBySignature.add(constructor.getRaw().getParameterTypes(), constructor);
        }
        this.addFlag(Flag.CONSTRUCTORS_CACHED);
    }

    @Override
    public Collection<IReflectConstructor<T>> getConstructors() {
        if (getClass() != ReflectClass.class) return IReflectClass.super.getConstructors();
        if (!this.hasFlag(Flag.CONSTRUCTORS_CACHED)) this.cacheConstructors();
        return this.constructors;
    }

    @Override
    public Collection<IReflectConstructor<T>> getConstructorsByFilter(Predicate<IReflectConstructor<T>> filter) {
        if (!this.hasFlag(Flag.CONSTRUCTORS_CACHED)) this.cacheConstructors();
        return this.constructors.stream().filter(filter).collect(Collectors.toUnmodifiableList());
    }

    @Override
    public Optional<IReflectConstructor<T>> findConstructorWithParameters(Class<?>... params) {
        if (getClass() != ReflectClass.class) return IReflectClass.super.findConstructorWithParameters(params);
        if (!this.hasFlag(Flag.CONSTRUCTORS_CACHED)) this.cacheConstructors();
        return Optional.ofNullable(this.constructorsBySignature.find(params));
    }

    @Override
    public IReflectConstructor<T> getConstructorWithParameters(Class<?> parameter) {
        if (getClass() != ReflectClass.class) return IReflectClass.super.getConstructorWithParameters(parameter);
        if (!this.hasFlag(Flag.CONSTRUCTORS_CACHED)) this.cacheConstructors();
        return this.constructorsBySignature.requireOne(parameter);
    }

    // Keep the common lookup small enough for HotSpot to inline along with the bound wrapper.
    // A collision falls back to the original index, including for non-interned names.
    private static final class NameIndex<M> {
        private final Map.Entry<String, M>[] slots;
        private final Map<String, M> collisions;

        @SuppressWarnings("unchecked")
        NameIndex(Map<String, M> entries) {
            this.slots = new Map.Entry[Math.max(1, Integer.highestOneBit(entries.size()) * 2)];
            boolean collided = false;
            for (Map.Entry<String, M> entry : entries.entrySet()) {
                int slot = entry.getKey().hashCode() & (slots.length - 1);
                if (slots[slot] != null) collided = true;
                else slots[slot] = entry;
            }
            this.collisions = collided ? entries : null;
        }

        M get(String name) {
            if (name == null) return null;
            Map.Entry<String, M> entry = slots[name.hashCode() & (slots.length - 1)];
            if (entry == null) return null;
            String key = entry.getKey();
            if (key == name || key.equals(name)) return entry.getValue();
            return collisions == null ? null : collisions.get(name);
        }
    }

    // Zero- and one-parameter lookups need neither a signature key nor a temporary array.
    private static final class Overloads<M> {
        private M zero;
        private Class<?> unaryType;
        private M unary;
        private Map<Class<?>, M> otherUnary;
        private Map<List<Class<?>>, M> many;

        void add(Class<?>[] parameters, M member) {
            if (parameters.length == 0) {
                if (zero == null) zero = member;
            } else if (parameters.length == 1) {
                // Most names have only one unary signature. Avoid a second map and lookup for it.
                if (unary == null) {
                    unaryType = parameters[0];
                    unary = member;
                } else if (parameters[0] != unaryType) {
                    if (otherUnary == null) otherUnary = new HashMap<>(2);
                    otherUnary.putIfAbsent(parameters[0], member);
                }
            } else {
                if (many == null) many = new HashMap<>(2);
                many.putIfAbsent(Arrays.asList(parameters), member);
            }
        }

        M find(Class<?>[] parameters) {
            if (parameters == null) return null;
            if (parameters.length == 0) return zero;
            if (parameters.length == 1) return findOne(parameters[0]);
            return many == null ? null : many.get(Arrays.asList(parameters));
        }

        private M findOne(Class<?> type) {
            if (type == unaryType) return unary;
            return otherUnary == null ? null : otherUnary.get(type);
        }

        M requireOne(Class<?> type) {
            M member = findOne(type);
            if (member == null) throw new NoSuchElementException("No value present");
            return member;
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * Returns the bound instance value, or {@code null} if none set.
     * </p>
     */
    @Override
    public T getValue() {
        return null;
    }

    /**
     * {@inheritDoc}
     */
    public IReflectClass<T> setValue(T instance) {
        return new ContextClass<>(this, instance);
    }

    /**
     * {@inheritDoc}
     *
     * @return the name of the class
     */
    @Override
    public String getName() {
        return this.type.getName();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getModifiers() {
        return this.type.getModifiers();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isAnnotationPresent(Class<? extends Annotation> annotation) {
        return this.type.isAnnotationPresent(annotation);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public <A extends Annotation> A getAnnotation(Class<A> annotation) {
        return this.type.getAnnotation(annotation);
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
        return this.type.getSimpleName();
    }
}
