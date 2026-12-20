<p align="center">
<h3 align="center">Reflect</h3>

------

<p align="center">
A lightweight Java threadsafe reflection utility library providing a fluent, cached API for inspecting and manipulating classes, fields, methods, constructors, annotations, and modifiers.
</p>

------

<p align="center">
<a href="https://github.com/CKATEPTb/Reflect?tab=LGPL-3.0-1-ov-file"><img alt="License" src="https://img.shields.io/github/license/CKATEPTb/Reflect"></a>
<a href="https://docs.gradle.org/8.14/release-notes.html"><img src="https://img.shields.io/badge/Gradle-8.14-brightgreen.svg?colorB=469C00&logo=gradle" alt=""></a>
<a href="https://repo.jyraf.com/service/rest/v1/search/assets/download?sort=version&repository=maven-releases&maven.groupId=dev.ckateptb.commons&maven.artifactId=Reflect&maven.extension=jar&maven.classifier=" target="_blank"><img alt="Download" src="https://img.shields.io/nexus/r/dev.ckateptb.commons/Reflect?server=https%3A%2F%2Frepo.jyraf.com"></a>
</p>

---

## ⚙️ Requirements

* Java 11 or above

## ✨ Features

* Fluent API: Chainable methods for inspecting classes, fields, methods, and constructors.

* Instance Binding: Easily bind and operate on existing object instances.

* Type-Safe Wrappers: Reflective handles provide compile-time safety and automatic generic casting.

* High Performance: Indexed member lookup and automatically linked field, method and constructor accessors.

* Thread-Safe Metadata: Concurrent lookups reuse immutable snapshots. Access to mutable target objects still follows Java's usual synchronization rules.

* Annotation & Modifier Queries: Simplified APIs to check annotations and modifiers on members.

* Functional Utilities: map, flatMap, and peek for functional-style reflection flows.

## ⚡ Performance

Average time per operation in nanoseconds (ns/op). **Lower is better.**

### Java 11

| Operation | Direct Java | Java reflection | Reflect |
|---|---:|---:|---:|
| Read `int` field | 1.17 | 2.46 | 2.60 |
| Write `int` field | 0.41 | 1.59 | 1.61 |
| Invoke `int add(int)` | 1.25 | 5.71 | 3.35 |
| Invoke `int add(int)` with existing `Object[]` | 1.54 | 2.80 | 2.72 |
| Invoke no-argument method | 1.17 | 2.61 | 2.07 |
| Invoke static method | 1.25 | 2.91 | 1.50 |
| Construct instance | 3.44 | 7.26 | 4.60 |
| Construct instance with existing `Object[]` | 3.06 | 3.95 | 3.72 |
| Lookup + read `int` field | — | 9.40 | 8.61 |
| Lookup + write `int` field | — | 8.99 | 7.91 |
| Lookup + invoke `int add(int)` | — | 22.31 | 11.13 |
| Lookup + invoke no-argument method | — | 18.68 | 8.84 |
| Lookup + construct instance | — | 17.00 | 6.52 |

### Java 25

| Operation | Direct Java | Java reflection | Reflect |
|---|---:|---:|---:|
| Read `int` field | 0.39 | 2.88 | 0.87 |
| Write `int` field | 0.42 | 2.57 | 0.94 |
| Invoke `int add(int)` | 0.41 | 4.12 | 1.53 |
| Invoke `int add(int)` with existing `Object[]` | 0.78 | 4.36 | 1.35 |
| Invoke no-argument method | 0.38 | 3.34 | 1.02 |
| Invoke static method | 0.31 | 2.51 | 0.76 |
| Construct instance | 2.08 | 4.80 | 2.49 |
| Construct instance with existing `Object[]` | 1.98 | 3.43 | 2.48 |
| Lookup + read `int` field | — | 12.94 | 4.79 |
| Lookup + write `int` field | — | 11.48 | 4.76 |
| Lookup + invoke `int add(int)` | — | 18.96 | 6.82 |
| Lookup + invoke no-argument method | — | 17.37 | 6.02 |
| Lookup + construct instance | — | 14.73 | 4.62 |

## 📦 Installation

⚙️ Gradle (Kotlin DSL – build.gradle.kts)

```kts
repositories {
    maven("https://repo.jyraf.com/repository/maven-public/")
}

dependencies {
    implementation("dev.ckateptb.commons:Reflect:<version>")
}
```

⚙️ Gradle (Groovy DSL – build.gradle)

```groovy
repositories {
    maven {
        url 'https://repo.jyraf.com/repository/maven-public/'
    }
}

dependencies {
    implementation "dev.ckateptb.commons:Reflect:<version>"
}
```

## 🧰 Usage

This guide walks you through the most common reflection tasks using the Reflect API, organized by categories. Inline
comments explain each step for clarity.

### 📦 Example Domain Classes

```java

@AllArgsConstructor
public class Person {
    private final String name;         // immutable name field
    private int age;                   // mutable age field

    public String greet(String other) { // simple greeting method
        return "Hello, " + other + "! I'm " + name;
    }
}
```

### 🔨 Constructors

```java
public void example() {
    // Get all declared constructors
    Reflect.on(Person.class)
        .getConstructors();

    // find* returns Optional — use when the constructor may not exist
    Reflect.on(Person.class)
        .findConstructorWithParameters(String.class, int.class)
        .ifPresent(ctor -> /* use ctor */);

    // get* throws NoSuchElementException — use when you are certain it exists
    Reflect.on(Person.class)
        .getConstructorWithParameters(String.class, int.class);

    // Default (no-arg) constructor
    Reflect.on(Person.class)
        .findDefaultConstructor()
        .ifPresent(ctor -> /* use ctor */);

    // Filter constructors; findFirst*/findLast* return Optional, getFirst*/getLast* throw
    Reflect.on(Person.class)
        .findFirstConstructorByFilter(c -> c.getParameters().size() == 2);
    Reflect.on(Person.class)
        .getLastConstructorWithAnnotation(Deprecated.class);
}
```

Creating Instances

```java
public void example() {
    // Create a new Person using the (String, int) constructor
    Person p = Reflect.on(Person.class)
        .getConstructorWithParameters(String.class, int.class)
        .invoke("Reflect", 3)   // returns IReflectClass<Person>
        .getValue();            // unwrap to Person
}
```

🧍 Instance Binding

```java
public void example() {
    // Bind an existing instance for field/method ops
    Person existing = new Person("Alice", 30);
    IReflectClass<Person> ctx = Reflect.on(existing);
    // or equivalently:
    ctx = Reflect.on(Person.class)
            .setValue(existing);
}
```

### 🔍 Fields

```java
public void example() {
    // List all fields
    Reflect.on(existing)
            .getFields();

    // String-typed fields only
    Reflect.on(Person.class)
        .getFieldsWithType(String.class);

    // Fields annotated with @Nullable
    Reflect.on(Person.class)
        .getFieldsWithAnnotation(Nullable.class);

    // find* returns Optional, get* throws — same pattern throughout the API
    Reflect.on(Person.class)
        .findFieldWithName("name")
        .ifPresent(field -> /* use field */);

    Reflect.on(Person.class)
        .getFieldWithName("name"); // throws if absent

    // findFirst*/findLast* for the first or last match in a collection
    Reflect.on(Person.class)
        .findFirstFieldWithType(String.class);
    Reflect.on(Person.class)
        .findLastFieldWithAnnotation(Nullable.class);
}
```

Getting and Setting Values

```java
public void example() {
    // Update a mutable instance field
    Reflect.on(existing)
        .<Integer>getFieldWithName("age")
        .setValue(30)
        .updateValue(old -> old + 1)
        .getValue(); // 31
}
```

### 🚀 Methods

```java
public void example() {
    // List all methods
    Reflect.on(Person.class)
        .getMethods();

    // Methods by name, return type, or parameters — return a collection
    Reflect.on(Person.class)
        .getMethodsWithName("greet");
    Reflect.on(Person.class)
        .getMethodsWithReturnType(String.class);
    Reflect.on(Person.class)
        .getMethodsWithParameters(String.class);

    // find* returns Optional, get* throws
    Reflect.on(Person.class)
        .findMethodWithNameAndParameters("greet", String.class)
        .ifPresent(m -> /* use m */);

    Reflect.on(Person.class)
        .getMethodWithNameAndParameters("greet", String.class); // throws if absent

    // findFirst*/findLast* for the first or last match in a collection
    Reflect.on(Person.class)
        .findFirstMethodWithReturnType(String.class);
    Reflect.on(Person.class)
        .getLastMethodByFilter(m -> m.getParameters().size() == 1);
}
```

Invocation Example

```java
public void example() {
    String msg = Reflect.on(existing)
            .getMethodWithNameAndParameters("greet", String.class)
            .invoke("World")         // returns IReflectClass<String>
            .<String>cast()          // cast reflector to String type
            .getValue();             // unwrap: "Hello, World! I'm Alice"
}
```

### Performance-sensitive code

`getValue()`, `setValue()` and `invoke()` automatically link and reuse accessors. No manual
handle setup, explicit receiver or extra execution step is required.

```java
int age = Reflect.on(existing).<Integer>getFieldWithName("age").getValue();
String message = Reflect.on(existing)
        .getMethodWithNameAndParameters("greet", String.class)
        .invoke("World").<String>cast().getValue();
```

In a loop on the same instance, keep the bound member to skip the name lookup as well:

```java
var age = Reflect.on(existing).<Integer>getFieldWithName("age");
var greet = Reflect.on(existing).getMethodWithNameAndParameters("greet", String.class).cast(String.class);
age.setValue(age.getValue() + 1);
String message = greet.invoke("World").getValue();
```

Reflect shares accessors, not receivers. A bound member retains its instance for as long
as you keep it. Recompile callers to pick up the fixed-arity `invoke` overloads for zero,
one and two arguments. Existing compiled calls and explicit `Object[]` arguments still work.
Module access rules apply.

### 🤝 Fluent Utilities

```java
public void example() {
    // Peek into the reflective chain for debugging
    Reflect.on(Person.class)
        .peek(rc -> System.out.println("Type: " + rc.getType()))
        .getFields()
        .forEach(f -> System.out.println(f.getName()));

    // Map and flatMap for functional flows
    int age = Reflect.on(existing)
            .map(rc -> rc.getFieldWithName("age").getValue())
            .peek(a -> System.out.println("Age before: " + a))
            .flatMap(a -> Reflect.on(a + 5))
            .getValue();  // computes new age value
}
```

### ⚠️ Note: For more detailed functionality and advanced use cases, please refer to the generated Javadoc or explore the full source code in the repository.

------

# 🛠️ Contributing

Contributions are welcome! Feel free to open an issue or submit a pull request.
