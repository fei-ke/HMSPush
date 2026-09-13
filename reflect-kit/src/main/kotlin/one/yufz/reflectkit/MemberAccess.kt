@file:Suppress("DEPRECATION")

package one.yufz.reflectkit

import java.lang.reflect.AccessibleObject
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Makes this reflection object accessible and returns the same object. */
fun <T : AccessibleObject> T.makeAccessible(): T = apply {
    isAccessible = true
}

/** Performs a normal reflective call. Existing hooks are not bypassed. */
fun Method.call(receiver: Any?, vararg arguments: Any?): Any? =
    makeAccessible().invoke(receiver, *arguments)

/** Performs a normal reflective call on a static method. */
fun Method.callStatic(vararg arguments: Any?): Any? {
    require(Modifier.isStatic(modifiers)) { "$this is not static" }
    return call(null, *arguments)
}

@JvmSynthetic
inline fun <reified T> Method.callAs(receiver: Any?, vararg arguments: Any?): T =
    call(receiver, *arguments) as T

@JvmSynthetic
inline fun <reified T> Method.callStaticAs(vararg arguments: Any?): T =
    callStatic(*arguments) as T

/** Creates an instance through this constructor. */
fun <T> Constructor<T>.construct(vararg arguments: Any?): T =
    makeAccessible().newInstance(*arguments)

/** Gets an instance field value. */
fun Field.getValue(receiver: Any): Any? {
    require(!Modifier.isStatic(modifiers)) { "$this is static" }
    return makeAccessible().get(receiver)
}

/** Sets an instance field value. */
fun Field.setValue(receiver: Any, value: Any?) {
    require(!Modifier.isStatic(modifiers)) { "$this is static" }
    makeAccessible().set(receiver, value)
}

/** Gets a static field value. */
fun Field.getStaticValue(): Any? {
    require(Modifier.isStatic(modifiers)) { "$this is not static" }
    return makeAccessible().get(null)
}

/** Sets a static field value. */
fun Field.setStaticValue(value: Any?) {
    require(Modifier.isStatic(modifiers)) { "$this is not static" }
    makeAccessible().set(null, value)
}

/** Finds and invokes this instance's zero-argument method. */
@Throws(NoSuchMethodException::class)
fun Any.callMethod(methodName: String): Any? =
    javaClass.findMethod(methodName).call(this)

/**
 * Finds and invokes a method using legacy Xposed best-match rules from the runtime arguments.
 *
 * It considers assignable supertypes/interfaces plus primitive boxing and widening. Varargs are
 * not expanded automatically; pass the array parameter explicitly, as legacy Xposed does.
 */
@Throws(NoSuchMethodException::class)
fun Any.callMethod(methodName: String, vararg arguments: Any?): Any? {
    return Reflectors[javaClass.classLoader].findRuntimeMethod(javaClass, methodName, arguments)
        .call(this, *arguments)
}

/**
 * Finds and invokes this instance's exact-signature method. Parameter types are explicit
 * so overload resolution is deterministic; runtime argument values are never inspected.
 */
@Throws(NoSuchMethodException::class)
fun Any.callMethod(
    methodName: String,
    parameterTypes: Array<out Class<*>>,
    vararg arguments: Any?,
): Any? = javaClass.findMethod(methodName, *parameterTypes).call(this, *arguments)

/** Finds and invokes this class's zero-argument static method. */
@Throws(NoSuchMethodException::class)
fun Class<*>.callStaticMethod(methodName: String): Any? =
    findMethod(methodName).callStatic()

/** Finds and invokes a static method using legacy Xposed best-match rules. */
@Throws(NoSuchMethodException::class)
fun Class<*>.callStaticMethod(methodName: String, vararg arguments: Any?): Any? {
    return Reflectors[classLoader].findRuntimeMethod(this, methodName, arguments)
        .callStatic(*arguments)
}

/**
 * Finds and invokes this class's exact-signature static method. Parameter types are explicit
 * so overload resolution is deterministic; runtime argument values are never inspected.
 */
@Throws(NoSuchMethodException::class)
fun Class<*>.callStaticMethod(
    methodName: String,
    parameterTypes: Array<out Class<*>>,
    vararg arguments: Any?,
): Any? = findMethod(methodName, *parameterTypes).callStatic(*arguments)

/**
 * Creates an instance through this class's exact-signature constructor. Parameter types are
 * explicit so overload resolution is deterministic; runtime argument values are never inspected.
 */
@Throws(NoSuchMethodException::class)
fun <T> Class<T>.newInstance(
    parameterTypes: Array<out Class<*>>,
    vararg arguments: Any?,
): T = Reflectors[classLoader].findConstructor(this, *parameterTypes).construct(*arguments)

/** Creates an instance using legacy Xposed best-match constructor rules. */
@Throws(NoSuchMethodException::class)
fun <T> Class<T>.newInstance(vararg arguments: Any?): T {
    return Reflectors[classLoader].findRuntimeConstructor(this, arguments).construct(*arguments)
}

/** Gets this instance's field, including a field declared by a superclass. */
@Throws(NoSuchFieldException::class)
fun Any.getField(fieldName: String): Any? =
    javaClass.findField(fieldName).getValue(this)

/** Sets this instance's field, including a field declared by a superclass. */
@Throws(NoSuchFieldException::class)
fun Any.setField(fieldName: String, value: Any?) {
    javaClass.findField(fieldName).setValue(this, value)
}

/** Gets this instance's field as [T], or returns `null` when its value is not a [T]. */
@JvmSynthetic
inline fun <reified T> Any.getOrNull(fieldName: String): T? = getField(fieldName) as? T

/** Gets this instance's field as [T]. */
@JvmSynthetic
inline operator fun <reified T> Any.get(fieldName: String): T = getField(fieldName) as T

/** Sets this instance's field. */
@JvmSynthetic
inline operator fun <reified T> Any.set(fieldName: String, value: T?) {
    setField(fieldName, value)
}

@JvmSynthetic
inline fun <reified T> Field.getValueAs(receiver: Any): T = getValue(receiver) as T

@JvmSynthetic
inline fun <reified T> Field.getStaticValueAs(): T = getStaticValue() as T
