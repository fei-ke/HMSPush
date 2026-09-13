package one.yufz.reflectkit

import java.lang.reflect.Array as ReflectArray
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves and caches reflection objects for one [ClassLoader].
 *
 * The reflector deliberately has no global default binding. Keeping it alongside the
 * target process or package lifecycle prevents one target's classes from leaking
 * into another target's lookup results.
 *
 * A `null` [classLoader] selects the bootstrap class loader.
 */
class Reflector @JvmOverloads constructor(
    val classLoader: ClassLoader? = ClassLoader.getSystemClassLoader(),
) {
    private val classCache = ConcurrentHashMap<String, Class<*>>()
    private val methodCache = ConcurrentHashMap<MethodKey, Method>()
    private val bestMethodCache = ConcurrentHashMap<BestMethodKey, Method>()
    private val constructorCache = ConcurrentHashMap<ConstructorKey, Constructor<*>>()
    private val bestConstructorCache = ConcurrentHashMap<BestConstructorKey, Constructor<*>>()
    private val fieldCache = ConcurrentHashMap<FieldKey, Field>()

    /** Loads a class without triggering its static initializer. */
    @Throws(ClassNotFoundException::class)
    fun findClass(className: String): Class<*> {
        val normalizedName = normalizeClassName(className)
        classCache[normalizedName]?.let { return it }

        val resolved = loadClass(normalizedName)
        return classCache.putIfAbsent(normalizedName, resolved) ?: resolved
    }

    /** Returns `null` only when the requested class cannot be found. */
    fun findClassOrNull(className: String): Class<*>? = try {
        findClass(className)
    } catch (_: ClassNotFoundException) {
        null
    }

    /** Finds a method declared directly by [owner]. */
    @Throws(NoSuchMethodException::class)
    fun findDeclaredMethod(
        owner: Class<*>,
        name: String,
        vararg parameterTypes: Class<*>,
    ): Method = findMethod(owner, name, parameterTypes, SearchMode.DECLARED)

    fun findDeclaredMethodOrNull(
        owner: Class<*>,
        name: String,
        vararg parameterTypes: Class<*>,
    ): Method? = try {
        findDeclaredMethod(owner, name, *parameterTypes)
    } catch (_: NoSuchMethodException) {
        null
    }

    /** Finds a directly declared method from a DEX-style member [descriptor]. */
    @Throws(ClassNotFoundException::class, NoSuchMethodException::class)
    fun findDeclaredMethod(descriptor: String): Method {
        val reference = Descriptor.parseMethod(descriptor)
        return findMethod(findClass(reference.owner), reference.name, reference.signature, SearchMode.DECLARED)
    }

    fun findDeclaredMethodOrNull(descriptor: String): Method? = try {
        findDeclaredMethod(descriptor)
    } catch (_: ReflectiveOperationException) {
        null
    }

    /** Finds a method on [owner] or one of its superclasses. */
    @Throws(NoSuchMethodException::class)
    fun findMethod(
        owner: Class<*>,
        name: String,
        vararg parameterTypes: Class<*>,
    ): Method = findMethod(owner, name, parameterTypes, SearchMode.SUPERCLASSES)

    fun findMethodOrNull(
        owner: Class<*>,
        name: String,
        vararg parameterTypes: Class<*>,
    ): Method? = try {
        findMethod(owner, name, *parameterTypes)
    } catch (_: NoSuchMethodException) {
        null
    }

    /** Finds a method from a DEX-style member [descriptor], walking superclasses. */
    @Throws(ClassNotFoundException::class, NoSuchMethodException::class)
    fun findMethod(descriptor: String): Method {
        val reference = Descriptor.parseMethod(descriptor)
        return findMethod(findClass(reference.owner), reference.name, reference.signature, SearchMode.SUPERCLASSES)
    }

    fun findMethodOrNull(descriptor: String): Method? = try {
        findMethod(descriptor)
    } catch (_: ReflectiveOperationException) {
        null
    }

    /**
     * Finds a method using legacy Xposed best-match rules derived from [arguments].
     *
     * Only successful resolutions are cached; a later dynamically added member remains visible
     * after an earlier miss.
     */
    @Throws(NoSuchMethodException::class)
    internal fun findRuntimeMethod(
        owner: Class<*>,
        name: String,
        arguments: Array<out Any?>,
    ): Method {
        require(name.isNotBlank()) { "Method name must not be blank" }
        val parameterTypes = arguments.map { it?.javaClass }
        val key = BestMethodKey(owner, name, parameterTypes)
        bestMethodCache[key]?.let { return it }

        val resolved = resolveBestMethod(owner, name, parameterTypes.toTypedArray())
        return bestMethodCache.putIfAbsent(key, resolved) ?: resolved
    }

    /** Finds a constructor using legacy Xposed best-match rules derived from [arguments]. */
    @Suppress("UNCHECKED_CAST")
    @Throws(NoSuchMethodException::class)
    internal fun <T> findRuntimeConstructor(
        owner: Class<T>,
        arguments: Array<out Any?>,
    ): Constructor<T> {
        val parameterTypes = arguments.map { it?.javaClass }
        val key = BestConstructorKey(owner, parameterTypes)
        bestConstructorCache[key]?.let { return it as Constructor<T> }

        val resolved = resolveBestConstructor(owner, parameterTypes.toTypedArray())
        return (bestConstructorCache.putIfAbsent(key, resolved) ?: resolved) as Constructor<T>
    }

    /** Finds a constructor declared by [owner]. Constructors are never inherited. */
    @Suppress("UNCHECKED_CAST")
    @Throws(NoSuchMethodException::class)
    fun <T> findConstructor(
        owner: Class<T>,
        vararg parameterTypes: Class<*>,
    ): Constructor<T> {
        val key = ConstructorKey(owner, parameterTypes.toList())
        constructorCache[key]?.let { return it as Constructor<T> }

        val resolved = owner.getDeclaredConstructor(*parameterTypes).makeAccessible()
        return (constructorCache.putIfAbsent(key, resolved) ?: resolved) as Constructor<T>
    }

    fun <T> findConstructorOrNull(
        owner: Class<T>,
        vararg parameterTypes: Class<*>,
    ): Constructor<T>? = try {
        findConstructor(owner, *parameterTypes)
    } catch (_: NoSuchMethodException) {
        null
    }

    /** Finds a constructor from a DEX-style member descriptor. */
    @Throws(ClassNotFoundException::class, NoSuchMethodException::class)
    fun findConstructor(descriptor: String): Constructor<*> {
        val reference = Descriptor.parseConstructor(descriptor)
        val owner = findClass(reference.owner)
        val key = ConstructorKey(owner, descriptor = reference.signature)
        constructorCache[key]?.let { return it }

        val resolved = owner.declaredConstructors.firstOrNull {
            Descriptor.constructorDescriptor(it) == reference.signature
        }?.makeAccessible() ?: throw NoSuchMethodException(
            "${owner.name}#<init>${reference.signature}",
        )
        return constructorCache.putIfAbsent(key, resolved) ?: resolved
    }

    fun findConstructorOrNull(descriptor: String): Constructor<*>? = try {
        findConstructor(descriptor)
    } catch (_: ReflectiveOperationException) {
        null
    }

    /** Finds a field declared directly by [owner]. */
    @Throws(NoSuchFieldException::class)
    fun findDeclaredField(owner: Class<*>, name: String): Field =
        findField(owner, name, SearchMode.DECLARED)

    fun findDeclaredFieldOrNull(owner: Class<*>, name: String): Field? = try {
        findDeclaredField(owner, name)
    } catch (_: NoSuchFieldException) {
        null
    }

    /** Finds a directly declared field from a DEX-style member [descriptor]. */
    @Throws(ClassNotFoundException::class, NoSuchFieldException::class)
    fun findDeclaredField(descriptor: String): Field {
        val reference = Descriptor.parseField(descriptor)
        return findField(findClass(reference.owner), reference.name, reference.type, SearchMode.DECLARED)
    }

    fun findDeclaredFieldOrNull(descriptor: String): Field? = try {
        findDeclaredField(descriptor)
    } catch (_: ReflectiveOperationException) {
        null
    }

    /** Finds a field on [owner] or one of its superclasses. */
    @Throws(NoSuchFieldException::class)
    fun findField(owner: Class<*>, name: String): Field =
        findField(owner, name, SearchMode.SUPERCLASSES)

    fun findFieldOrNull(owner: Class<*>, name: String): Field? = try {
        findField(owner, name)
    } catch (_: NoSuchFieldException) {
        null
    }

    /** Finds a field from a DEX-style member [descriptor], walking superclasses. */
    @Throws(ClassNotFoundException::class, NoSuchFieldException::class)
    fun findField(descriptor: String): Field {
        val reference = Descriptor.parseField(descriptor)
        return findField(findClass(reference.owner), reference.name, reference.type, SearchMode.SUPERCLASSES)
    }

    fun findFieldOrNull(descriptor: String): Field? = try {
        findField(descriptor)
    } catch (_: ReflectiveOperationException) {
        null
    }

    /** Drops all strong references retained by this reflector. */
    fun clearCache() {
        classCache.clear()
        methodCache.clear()
        bestMethodCache.clear()
        constructorCache.clear()
        bestConstructorCache.clear()
        fieldCache.clear()
    }

    private fun findMethod(
        owner: Class<*>,
        name: String,
        parameterTypes: Array<out Class<*>>,
        mode: SearchMode,
    ): Method {
        require(name.isNotBlank()) { "Method name must not be blank" }
        val key = MethodKey(owner, name, parameterTypes = parameterTypes.toList(), mode = mode)
        methodCache[key]?.let { return it }

        val resolved = when (mode) {
            SearchMode.DECLARED -> owner.getDeclaredMethod(name, *parameterTypes)
            SearchMode.SUPERCLASSES -> findMethodInSuperclasses(owner, name, parameterTypes)
        }.makeAccessible()
        return methodCache.putIfAbsent(key, resolved) ?: resolved
    }

    private fun findMethod(
        owner: Class<*>,
        name: String,
        descriptor: String,
        mode: SearchMode,
    ): Method {
        require(name.isNotBlank()) { "Method name must not be blank" }
        val normalizedDescriptor = Descriptor.normalizeMethod(descriptor)
        val key = MethodKey(owner, name, descriptor = normalizedDescriptor, mode = mode)
        methodCache[key]?.let { return it }

        val resolved = when (mode) {
            SearchMode.DECLARED -> findDeclaredMethodByDescriptor(owner, name, normalizedDescriptor)
            SearchMode.SUPERCLASSES -> findMethodInSuperclasses(owner, name, normalizedDescriptor)
        }.makeAccessible()
        return methodCache.putIfAbsent(key, resolved) ?: resolved
    }

    private fun findField(owner: Class<*>, name: String, mode: SearchMode): Field {
        require(name.isNotBlank()) { "Field name must not be blank" }
        val key = FieldKey(owner, name, mode = mode)
        fieldCache[key]?.let { return it }

        val resolved = when (mode) {
            SearchMode.DECLARED -> owner.getDeclaredField(name)
            SearchMode.SUPERCLASSES -> findFieldInSuperclasses(owner, name)
        }.makeAccessible()
        return fieldCache.putIfAbsent(key, resolved) ?: resolved
    }

    private fun findField(
        owner: Class<*>,
        name: String,
        descriptor: String,
        mode: SearchMode,
    ): Field {
        require(name.isNotBlank()) { "Field name must not be blank" }
        val normalizedDescriptor = Descriptor.normalizeField(descriptor)
        val key = FieldKey(owner, name, descriptor = normalizedDescriptor, mode = mode)
        fieldCache[key]?.let { return it }

        val resolved = when (mode) {
            SearchMode.DECLARED -> findDeclaredFieldByDescriptor(owner, name, normalizedDescriptor)
            SearchMode.SUPERCLASSES -> findFieldInSuperclasses(owner, name, normalizedDescriptor)
        }.makeAccessible()
        return fieldCache.putIfAbsent(key, resolved) ?: resolved
    }

    @Throws(NoSuchMethodException::class)
    private fun findDeclaredMethodByDescriptor(owner: Class<*>, name: String, descriptor: String): Method =
        owner.declaredMethods.firstOrNull {
            it.name == name && Descriptor.methodDescriptor(it) == descriptor
        } ?: throw NoSuchMethodException("${owner.name}#$name$descriptor")

    @Throws(NoSuchFieldException::class)
    private fun findDeclaredFieldByDescriptor(owner: Class<*>, name: String, descriptor: String): Field =
        owner.declaredFields.firstOrNull {
            it.name == name && Descriptor.fieldDescriptor(it) == descriptor
        } ?: throw NoSuchFieldException("${owner.name}#$name:$descriptor")

    @Throws(NoSuchMethodException::class)
    private fun findMethodInSuperclasses(
        owner: Class<*>,
        name: String,
        parameterTypes: Array<out Class<*>>,
    ): Method {
        var current: Class<*>? = owner
        while (current != null) {
            try {
                return current.getDeclaredMethod(name, *parameterTypes)
            } catch (_: NoSuchMethodException) {
                current = current.superclass
            }
        }
        throw NoSuchMethodException(memberDescription(owner, name, parameterTypes))
    }

    @Throws(NoSuchMethodException::class)
    private fun findMethodInSuperclasses(owner: Class<*>, name: String, descriptor: String): Method {
        var current: Class<*>? = owner
        while (current != null) {
            current.declaredMethods.firstOrNull {
                it.name == name && Descriptor.methodDescriptor(it) == descriptor
            }?.let { return it }
            current = current.superclass
        }
        throw NoSuchMethodException("${owner.name}#$name$descriptor")
    }

    @Throws(NoSuchFieldException::class)
    private fun findFieldInSuperclasses(owner: Class<*>, name: String): Field {
        var current: Class<*>? = owner
        while (current != null) {
            try {
                return current.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        throw NoSuchFieldException("${owner.name}#$name")
    }

    @Throws(NoSuchFieldException::class)
    private fun findFieldInSuperclasses(owner: Class<*>, name: String, descriptor: String): Field {
        var current: Class<*>? = owner
        while (current != null) {
            current.declaredFields.firstOrNull {
                it.name == name && Descriptor.fieldDescriptor(it) == descriptor
            }?.let { return it }
            current = current.superclass
        }
        throw NoSuchFieldException("${owner.name}#$name:$descriptor")
    }

    @Throws(ClassNotFoundException::class)
    private fun loadClass(normalizedName: String): Class<*> {
        PRIMITIVE_CLASSES[normalizedName]?.let { return it }

        if (normalizedName.endsWith("[]")) {
            var componentName = normalizedName
            var dimensions = 0
            while (componentName.endsWith("[]")) {
                componentName = componentName.dropLast(2)
                dimensions++
            }
            val componentClass = loadClass(componentName)
            if (componentClass == Void.TYPE) {
                throw ClassNotFoundException("Array component type cannot be void: $normalizedName")
            }
            return ReflectArray.newInstance(componentClass, *IntArray(dimensions)).javaClass
        }

        if (normalizedName.startsWith("[")) {
            return Class.forName(normalizedName, false, classLoader)
        }

        val binaryName = if (normalizedName.startsWith('L') && normalizedName.endsWith(';')) {
            normalizedName.substring(1, normalizedName.length - 1)
        } else {
            normalizedName
        }
        return loadReferenceClass(binaryName)
    }

    @Throws(ClassNotFoundException::class)
    private fun loadReferenceClass(binaryName: String): Class<*> {
        var candidate = binaryName
        var firstFailure: ClassNotFoundException? = null
        while (true) {
            try {
                return Class.forName(candidate, false, classLoader)
            } catch (failure: ClassNotFoundException) {
                if (firstFailure == null) firstFailure = failure
            }

            val separator = candidate.lastIndexOf('.')
            if (separator < 0) throw checkNotNull(firstFailure)
            candidate = candidate.substring(0, separator) + '$' + candidate.substring(separator + 1)
        }
    }

    private enum class SearchMode {
        DECLARED,
        SUPERCLASSES,
    }

    private data class MethodKey(
        val owner: Class<*>,
        val name: String,
        val parameterTypes: List<Class<*>> = emptyList(),
        val descriptor: String? = null,
        val mode: SearchMode,
    )

    private data class BestMethodKey(
        val owner: Class<*>,
        val name: String,
        val parameterTypes: List<Class<*>?>,
    )

    private data class ConstructorKey(
        val owner: Class<*>,
        val parameterTypes: List<Class<*>> = emptyList(),
        val descriptor: String? = null,
    )

    private data class BestConstructorKey(
        val owner: Class<*>,
        val parameterTypes: List<Class<*>?>,
    )

    private data class FieldKey(
        val owner: Class<*>,
        val name: String,
        val descriptor: String? = null,
        val mode: SearchMode,
    )

    companion object {
        private val PRIMITIVE_CLASSES = mapOf(
            "boolean" to Boolean::class.javaPrimitiveType!!,
            "Z" to Boolean::class.javaPrimitiveType!!,
            "byte" to Byte::class.javaPrimitiveType!!,
            "B" to Byte::class.javaPrimitiveType!!,
            "char" to Char::class.javaPrimitiveType!!,
            "C" to Char::class.javaPrimitiveType!!,
            "short" to Short::class.javaPrimitiveType!!,
            "S" to Short::class.javaPrimitiveType!!,
            "int" to Int::class.javaPrimitiveType!!,
            "I" to Int::class.javaPrimitiveType!!,
            "long" to Long::class.javaPrimitiveType!!,
            "J" to Long::class.javaPrimitiveType!!,
            "float" to Float::class.javaPrimitiveType!!,
            "F" to Float::class.javaPrimitiveType!!,
            "double" to Double::class.javaPrimitiveType!!,
            "D" to Double::class.javaPrimitiveType!!,
            "void" to Void.TYPE,
            "V" to Void.TYPE,
        )

        @JvmStatic
        fun bootstrap(): Reflector = Reflector(null)

        private fun normalizeClassName(className: String): String {
            require(className.isNotBlank()) { "Class name must not be blank" }
            return className.trim().replace('/', '.')
        }

        private fun memberDescription(
            owner: Class<*>,
            name: String,
            parameterTypes: Array<out Class<*>>,
        ): String = buildString {
            append(owner.name).append('#').append(name).append('(')
            parameterTypes.joinTo(this, separator = ",") { it.name }
            append(')')
        }
    }
}
