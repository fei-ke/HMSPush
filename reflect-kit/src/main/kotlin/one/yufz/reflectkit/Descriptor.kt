package one.yufz.reflectkit

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/** Internal representation and utilities for DEX-style member descriptors. */
internal object Descriptor {
    internal data class MethodReference(
        val owner: String,
        val name: String,
        val signature: String,
    )

    internal data class FieldReference(
        val owner: String,
        val name: String,
        val type: String,
    )

    private val primitiveDescriptors = mapOf(
        Boolean::class.javaPrimitiveType!! to "Z",
        Byte::class.javaPrimitiveType!! to "B",
        Char::class.javaPrimitiveType!! to "C",
        Short::class.javaPrimitiveType!! to "S",
        Int::class.javaPrimitiveType!! to "I",
        Long::class.javaPrimitiveType!! to "J",
        Float::class.javaPrimitiveType!! to "F",
        Double::class.javaPrimitiveType!! to "D",
        Void.TYPE to "V",
    )

    fun parseMethod(descriptor: String): MethodReference {
        val (owner, member) = splitMember(descriptor)
        val parametersStart = member.indexOf('(')
        require(parametersStart > 0) { "Invalid method descriptor: $descriptor" }

        val name = member.substring(0, parametersStart)
        return MethodReference(owner, name, normalizeMethod(member.substring(parametersStart)))
    }

    fun parseConstructor(descriptor: String): MethodReference = parseMethod(descriptor).also {
        require(it.name == "<init>" && it.signature.substringAfterLast(')') == "V") {
            "Invalid constructor descriptor: $descriptor"
        }
    }

    fun parseField(descriptor: String): FieldReference {
        val (owner, member) = splitMember(descriptor)
        val typeSeparator = member.indexOf(':')
        require(typeSeparator > 0 && typeSeparator < member.lastIndex) {
            "Invalid field descriptor: $descriptor"
        }

        val name = member.substring(0, typeSeparator)
        return FieldReference(owner, name, normalizeField(member.substring(typeSeparator + 1)))
    }

    fun normalizeMethod(descriptor: String): String =
        descriptor.trim().replace('.', '/').also {
            require(it.startsWith('(') && it.indexOf(')') > 0) {
                "Invalid method descriptor: $descriptor"
            }
        }

    fun normalizeField(descriptor: String): String =
        descriptor.trim().replace('.', '/').also {
            require(it.isNotEmpty() && !it.startsWith('(')) {
                "Invalid field descriptor: $descriptor"
            }
        }

    fun methodDescriptor(method: Method): String = buildString {
        append('(')
        method.parameterTypes.forEach { append(typeDescriptor(it)) }
        append(')').append(typeDescriptor(method.returnType))
    }

    fun constructorDescriptor(constructor: Constructor<*>): String = buildString {
        append('(')
        constructor.parameterTypes.forEach { append(typeDescriptor(it)) }
        append(")V")
    }

    fun fieldDescriptor(field: Field): String = typeDescriptor(field.type)

    private fun splitMember(descriptor: String): Pair<String, String> {
        val normalized = descriptor.trim().replace('.', '/')
        val separator = normalized.indexOf("->")
        require(separator > 0 && separator == normalized.lastIndexOf("->")) {
            "Invalid member descriptor: $descriptor"
        }

        val owner = normalized.substring(0, separator)
        val member = normalized.substring(separator + 2)
        require(owner.startsWith('L') && owner.endsWith(';') && owner.length > 2 && member.isNotEmpty()) {
            "Invalid member descriptor: $descriptor"
        }
        return owner to member
    }

    private fun typeDescriptor(type: Class<*>): String = when {
        type.isPrimitive -> checkNotNull(primitiveDescriptors[type])
        type.isArray -> type.name.replace('.', '/')
        else -> "L${type.name.replace('.', '/')};"
    }
}
