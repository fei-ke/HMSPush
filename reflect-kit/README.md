# ReflectKit

Small, framework-neutral reflection utilities for JVM and Android code.

The module has no dependency on legacy Xposed, libxposed, or DexKit. A caller
may use ordinary reflection for any `ClassLoader`, use DexKit for obfuscated
targets, and pass the resulting `Method` or `Constructor` to a hook library.

## Lookup and caching

Use `Reflectors` to obtain the shared reflector for a target class loader:

```kotlin
val reflector = Reflectors[targetClassLoader]

val targetClass = reflector.findClass("com.example.Target")
val method = reflector.findMethod(
    targetClass,
    "execute",
    String::class.java,
)
val field = reflector.findField(targetClass, "state")

val descriptorMethod = reflector.findMethod(
    "Lcom/example/Target;->execute(Ljava/lang/String;)Ljava/lang/Object;",
)
val descriptorField = reflector.findField(
    "Lcom/example/Target;->state:Ljava/lang/Object;",
)
val descriptorConstructor = reflector.findConstructor(
    "Lcom/example/Target;-><init>(Ljava/lang/String;)V",
)
```

The registry keys scopes by ClassLoader identity, so equal class names loaded by
different loaders cannot share cached reflection objects. Callers do not need to
retain the reflector themselves. `Reflectors.system` and
`Reflectors.bootstrap` cover the common global loaders.

For an explicitly unloaded plugin or dynamically created ClassLoader, call
`Reflectors.release(classLoader)`. `Reflectors.clearAll()` releases all reflectors owned
by the current module generation. A directly constructed `Reflector`
remains available when isolated caches are preferable.

`findDeclaredMethod` and `findDeclaredField` inspect only the supplied class.
`findMethod` and `findField` also walk its superclass chain. Constructors are
always declared by their owning class.

DEX-style member descriptors include the declaring type and member name. Methods
use `Lowner;->name(parameters)return`, while fields use `Lowner;->name:type`.
Constructors use the method form with the fixed name `<init>` and return type
`V`, for example `Lowner;-><init>(I)V`. The owner/member form is DEX-style;
the primitive, object, and array type descriptors are JVM-compatible.
Matching is exact and can distinguish compiler-generated bridge methods with
different return types. The descriptor's owner is the starting class for
superclass lookup.

The convenience extensions keep class resolution and member lookup separate.
A ClassLoader resolves a class, then the resulting Class finds its methods:

```kotlin
val targetClass = targetClassLoader.findClass("com.example.Target")

val method = targetClass.findMethod(
    "execute",
    String::class.java,
)

val declaredMethod = targetClass.findDeclaredMethod(
    "execute",
    String::class.java,
)

val descriptorMethod = targetClassLoader.findMethod(
    "Lcom/example/Target;->execute(Ljava/lang/String;)Ljava/lang/Object;",
)
```

`ClassLoader.findClass`, DEX-style member descriptor lookups, and the `Class`
method and field lookup extensions all have `OrNull` variants. `findMethod` and
`findField` walk superclasses, while their `findDeclared` counterparts only
inspect the descriptor's owner or receiver class. Parameter and descriptor
matching is exact; these functions never guess an overload from runtime values.

Successful lookups are cached inside the reflector. Missing classes and members are
not cached, so a later lookup can observe dynamically added code. Call
`clearCache()` to release all reflection objects retained by a reflector.

Class lookup does not run static initializers. It accepts binary names, Java
array names, JVM descriptors, primitive names, slash-separated names, and
canonical nested-class names.

## Access

```kotlin
val result = method.call(instance, "argument")
val state = field.getValue(instance)
field.setValue(instance, replacement)

val staticMethodResult = staticMethod.callStatic("argument")
val staticValue = staticField.getStaticValue()
staticField.setStaticValue(replacement)
```

For call sites that prefer the `XPosedX.kt` extension style, the same
exact-signature operations are available directly on a class. Unlike Xposed's
runtime-argument overload selection, ReflectKit requires parameter types when
an invocation has arguments:

```kotlin
val instance = targetClass.newInstance(
    arrayOf(String::class.java),
    "argument",
)
val result = targetClass.callStaticMethod(
    "execute",
    arrayOf(String::class.java),
    "argument",
)
```

For the common instance case, the same lookup and access can be written in one
step. Field and method lookup still walk superclasses. Method parameter types
are deliberately explicit, so ReflectKit does not guess among overloads from
runtime argument values:

```kotlin
val state = instance.getField("state")
instance.setField("state", replacement)
val typedState: State = instance["state"]

val result = instance.callMethod(
    "execute",
    arrayOf(String::class.java),
    "argument",
)
val ready = instance.callMethod("isReady")
```

When overloads are ambiguous, pass the intended signature explicitly. A Kotlin
cast such as `value as Number` can document the intended type, but the
`parameterTypes` array is what controls reflective lookup:

```kotlin
val result = instance.callMethod(
    "execute",
    arrayOf(Number::class.java),
    value as Number,
)
```

These are normal reflection calls. Calling a hooked method will execute its hook
chain; this library does not provide a framework-specific "invoke original"
operation. Target exceptions retain Java reflection's standard
`InvocationTargetException` wrapper.
