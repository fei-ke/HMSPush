package one.yufz.reflectkit

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Resolves a class without running its static initializer. The process-local
 * shared reflector for this ClassLoader is reused.
 */
@Throws(ClassNotFoundException::class)
fun ClassLoader?.findClass(className: String): Class<*> =
    reflector().findClass(className)

/** Returns `null` when the class cannot be resolved by this ClassLoader. */
fun ClassLoader?.findClassOrNull(className: String): Class<*>? =
    reflector().findClassOrNull(className)

/** Finds a method from a DEX-style member descriptor such as `Lpkg/Owner;->name(I)V`. */
@Throws(ClassNotFoundException::class, NoSuchMethodException::class)
fun ClassLoader?.findMethod(descriptor: String): Method =
    reflector().findMethod(descriptor)

/** Returns `null` when the descriptor's owner or method cannot be found. */
fun ClassLoader?.findMethodOrNull(descriptor: String): Method? =
    reflector().findMethodOrNull(descriptor)

/** Finds a directly declared method from a DEX-style member descriptor. */
@Throws(ClassNotFoundException::class, NoSuchMethodException::class)
fun ClassLoader?.findDeclaredMethod(descriptor: String): Method =
    reflector().findDeclaredMethod(descriptor)

/** Returns `null` when the descriptor's owner does not directly declare the method. */
fun ClassLoader?.findDeclaredMethodOrNull(descriptor: String): Method? =
    reflector().findDeclaredMethodOrNull(descriptor)

/** Finds a constructor from a DEX-style member descriptor such as `Lpkg/Owner;-><init>(I)V`. */
@Throws(ClassNotFoundException::class, NoSuchMethodException::class)
fun ClassLoader?.findConstructor(descriptor: String): Constructor<*> =
    reflector().findConstructor(descriptor)

/** Returns `null` when the descriptor's owner or constructor cannot be found. */
fun ClassLoader?.findConstructorOrNull(descriptor: String): Constructor<*>? =
    reflector().findConstructorOrNull(descriptor)

/** Finds a field from a DEX-style member descriptor such as `Lpkg/Owner;->name:I`. */
@Throws(ClassNotFoundException::class, NoSuchFieldException::class)
fun ClassLoader?.findField(descriptor: String): Field =
    reflector().findField(descriptor)

/** Returns `null` when the descriptor's owner or field cannot be found. */
fun ClassLoader?.findFieldOrNull(descriptor: String): Field? =
    reflector().findFieldOrNull(descriptor)

/** Finds a directly declared field from a DEX-style member descriptor. */
@Throws(ClassNotFoundException::class, NoSuchFieldException::class)
fun ClassLoader?.findDeclaredField(descriptor: String): Field =
    reflector().findDeclaredField(descriptor)

/** Returns `null` when the descriptor's owner does not directly declare the field. */
fun ClassLoader?.findDeclaredFieldOrNull(descriptor: String): Field? =
    reflector().findDeclaredFieldOrNull(descriptor)

/**
 * Finds an exact-signature method on this class or one of its superclasses.
 * The shared reflector associated with this class's defining ClassLoader is reused.
 */
@Throws(NoSuchMethodException::class)
fun Class<*>.findMethod(
    methodName: String,
    vararg parameterTypes: Class<*>,
): Method = reflector().findMethod(this, methodName, *parameterTypes)

/** Returns `null` when the exact-signature method cannot be found. */
fun Class<*>.findMethodOrNull(
    methodName: String,
    vararg parameterTypes: Class<*>,
): Method? = reflector().findMethodOrNull(this, methodName, *parameterTypes)

/** Finds an exact-signature method declared directly by this class. */
@Throws(NoSuchMethodException::class)
fun Class<*>.findDeclaredMethod(
    methodName: String,
    vararg parameterTypes: Class<*>,
): Method = reflector().findDeclaredMethod(this, methodName, *parameterTypes)

/** Returns `null` when this class does not directly declare the method. */
fun Class<*>.findDeclaredMethodOrNull(
    methodName: String,
    vararg parameterTypes: Class<*>,
): Method? = reflector().findDeclaredMethodOrNull(this, methodName, *parameterTypes)

/** Finds a field on this class or one of its superclasses. */
@Throws(NoSuchFieldException::class)
fun Class<*>.findField(fieldName: String): Field =
    reflector().findField(this, fieldName)

/** Returns `null` when the field cannot be found. */
fun Class<*>.findFieldOrNull(fieldName: String): Field? =
    reflector().findFieldOrNull(this, fieldName)

/** Finds a field declared directly by this class. */
@Throws(NoSuchFieldException::class)
fun Class<*>.findDeclaredField(fieldName: String): Field =
    reflector().findDeclaredField(this, fieldName)

/** Returns `null` when this class does not directly declare the field. */
fun Class<*>.findDeclaredFieldOrNull(fieldName: String): Field? =
    reflector().findDeclaredFieldOrNull(this, fieldName)

private fun Class<*>.reflector(): Reflector = classLoader.reflector()
