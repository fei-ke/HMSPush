package one.yufz.reflectkit

import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Resolves members with the same compatibility and cost rules as legacy
 * `XposedHelpers.findMethodBestMatch` / `findConstructorBestMatch`.
 *
 * A vararg declaration is matched only when the caller passes its array parameter explicitly,
 * just as the legacy implementation does; expanded vararg arguments are not repacked here.
 */
internal fun resolveBestMethod(
    owner: Class<*>,
    name: String,
    parameterTypes: Array<Class<*>?>,
): Method {
    findDeclaredExactMethod(owner, name, parameterTypes)?.let { return it }

    var bestMatch: Method? = null
    var current: Class<*>? = owner
    var considerPrivateMethods = true
    while (current != null) {
        current.declaredMethods.forEach { candidate ->
            if (!considerPrivateMethods && Modifier.isPrivate(candidate.modifiers)) return@forEach
            if (candidate.name != name || !parameterTypes.isAssignableTo(candidate.parameterTypes)) {
                return@forEach
            }
            if (bestMatch == null || candidate.parameterTypes.isBetterMatchThan(
                    bestMatch.parameterTypes,
                    parameterTypes,
                )
            ) {
                bestMatch = candidate
            }
        }
        considerPrivateMethods = false
        current = current.superclass
    }

    return bestMatch?.makeAccessible()
        ?: throw NoSuchMethodException(memberDescription(owner, name, parameterTypes))
}

/** Resolves constructors using the same matching rules as [resolveBestMethod]. */
internal fun resolveBestConstructor(
    owner: Class<*>,
    parameterTypes: Array<Class<*>?>,
): Constructor<*> {
    findDeclaredExactConstructor(owner, parameterTypes)?.let { return it }

    var bestMatch: Constructor<*>? = null
    owner.declaredConstructors.forEach { candidate ->
        if (!parameterTypes.isAssignableTo(candidate.parameterTypes)) return@forEach
        if (bestMatch == null || candidate.parameterTypes.isBetterMatchThan(
                bestMatch.parameterTypes,
                parameterTypes,
            )
        ) {
            bestMatch = candidate
        }
    }

    return bestMatch?.makeAccessible()
        ?: throw NoSuchMethodException(memberDescription(owner, "<init>", parameterTypes))
}

private fun findDeclaredExactMethod(
    owner: Class<*>,
    name: String,
    parameterTypes: Array<Class<*>?>,
): Method? {
    val exactParameterTypes = parameterTypes.requireNonNullTypes() ?: return null
    return try {
        owner.getDeclaredMethod(name, *exactParameterTypes).makeAccessible()
    } catch (_: NoSuchMethodException) {
        null
    }
}

private fun findDeclaredExactConstructor(
    owner: Class<*>,
    parameterTypes: Array<Class<*>?>,
): Constructor<*>? {
    val exactParameterTypes = parameterTypes.requireNonNullTypes() ?: return null
    return try {
        owner.getDeclaredConstructor(*exactParameterTypes).makeAccessible()
    } catch (_: NoSuchMethodException) {
        null
    }
}

private fun Array<Class<*>?>.requireNonNullTypes(): Array<Class<*>>? =
    if (any { it == null }) null else map { checkNotNull(it) }.toTypedArray()

private fun Array<Class<*>?>.isAssignableTo(targetTypes: Array<Class<*>>): Boolean =
    size == targetTypes.size && indices.all { index ->
        isAssignable(this[index], targetTypes[index])
    }

private fun isAssignable(source: Class<*>?, target: Class<*>): Boolean {
    if (source == null) return !target.isPrimitive

    var normalizedSource = source
    if (normalizedSource.isPrimitive && !target.isPrimitive) {
        normalizedSource = PRIMITIVE_TO_WRAPPER[normalizedSource] ?: return false
    }
    if (target.isPrimitive && !normalizedSource.isPrimitive) {
        normalizedSource = WRAPPER_TO_PRIMITIVE[normalizedSource] ?: return false
    }

    if (normalizedSource == target) return true
    if (!normalizedSource.isPrimitive) return target.isAssignableFrom(normalizedSource)
    if (!target.isPrimitive) return false

    return when (normalizedSource) {
        Int::class.javaPrimitiveType -> target in primitiveTypesOf(Long::class, Float::class, Double::class)
        Long::class.javaPrimitiveType -> target in primitiveTypesOf(Float::class, Double::class)
        Float::class.javaPrimitiveType -> target == Double::class.javaPrimitiveType
        Char::class.javaPrimitiveType,
        Short::class.javaPrimitiveType -> target in primitiveTypesOf(Int::class, Long::class, Float::class, Double::class)
        Byte::class.javaPrimitiveType -> target in primitiveTypesOf(
            Short::class,
            Int::class,
            Long::class,
            Float::class,
            Double::class,
        )
        else -> false
    }
}

private fun primitiveTypesOf(vararg types: kotlin.reflect.KClass<*>): Set<Class<*>> =
    types.mapTo(linkedSetOf()) { checkNotNull(it.javaPrimitiveType) }

private fun Array<Class<*>>.isBetterMatchThan(
    currentBestTypes: Array<Class<*>>,
    actualTypes: Array<Class<*>?>,
): Boolean = transformationCost(actualTypes, this) < transformationCost(actualTypes, currentBestTypes)

private fun transformationCost(actualTypes: Array<Class<*>?>, targetTypes: Array<Class<*>>): Float =
    actualTypes.indices.sumOf { index -> objectTransformationCost(actualTypes[index], targetTypes[index]).toDouble() }
        .toFloat()

private fun objectTransformationCost(source: Class<*>?, target: Class<*>): Float {
    if (target.isPrimitive) return primitivePromotionCost(source, target)

    var current = source
    var cost = 0f
    while (current != null && current != target) {
        if (target.isInterface && isAssignable(current, target)) {
            cost += INTERFACE_MATCH_PENALTY
            break
        }
        cost += SUPERCLASS_MATCH_PENALTY
        current = current.superclass
    }
    if (current == null) cost += OBJECT_MATCH_PENALTY
    return cost
}

private fun primitivePromotionCost(source: Class<*>?, target: Class<*>): Float {
    var current = source ?: return Float.MAX_VALUE
    var cost = 0f
    if (!current.isPrimitive) {
        cost += UNBOXING_PENALTY
        current = WRAPPER_TO_PRIMITIVE[current] ?: return Float.MAX_VALUE
    }
    for (index in PRIMITIVE_PROMOTION_ORDER.indices) {
        if (current == target) break
        if (current == PRIMITIVE_PROMOTION_ORDER[index]) {
            cost += PRIMITIVE_WIDENING_PENALTY
            if (index < PRIMITIVE_PROMOTION_ORDER.lastIndex) {
                current = PRIMITIVE_PROMOTION_ORDER[index + 1]
            }
        }
    }
    return cost
}

private fun memberDescription(
    owner: Class<*>,
    name: String,
    parameterTypes: Array<Class<*>?>,
): String = buildString {
    append(owner.name).append('#').append(name).append('(')
    parameterTypes.joinTo(this, separator = ",") { it?.name ?: "null" }
    append(')')
}

private val PRIMITIVE_TO_WRAPPER = mapOf(
    Boolean::class.javaPrimitiveType!! to Boolean::class.javaObjectType,
    Byte::class.javaPrimitiveType!! to Byte::class.javaObjectType,
    Char::class.javaPrimitiveType!! to Char::class.javaObjectType,
    Double::class.javaPrimitiveType!! to Double::class.javaObjectType,
    Float::class.javaPrimitiveType!! to Float::class.javaObjectType,
    Int::class.javaPrimitiveType!! to Int::class.javaObjectType,
    Long::class.javaPrimitiveType!! to Long::class.javaObjectType,
    Short::class.javaPrimitiveType!! to Short::class.javaObjectType,
)

private val WRAPPER_TO_PRIMITIVE = PRIMITIVE_TO_WRAPPER.entries.associate { (primitive, wrapper) ->
    wrapper to primitive
}

private val PRIMITIVE_PROMOTION_ORDER = arrayOf(
    Byte::class.javaPrimitiveType!!,
    Short::class.javaPrimitiveType!!,
    Char::class.javaPrimitiveType!!,
    Int::class.javaPrimitiveType!!,
    Long::class.javaPrimitiveType!!,
    Float::class.javaPrimitiveType!!,
    Double::class.javaPrimitiveType!!,
)

private const val UNBOXING_PENALTY = 0.1f
private const val PRIMITIVE_WIDENING_PENALTY = 0.1f
private const val INTERFACE_MATCH_PENALTY = 0.25f
private const val SUPERCLASS_MATCH_PENALTY = 1f
private const val OBJECT_MATCH_PENALTY = 1.5f
