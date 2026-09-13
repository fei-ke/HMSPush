package one.yufz.reflectkit

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class ReflectorTest {
    private val reflector = Reflector(javaClass.classLoader)

    @After
    fun restoreStaticState() {
        Child.staticValue = "initial"
        Reflectors.clearAll()
    }

    @Test
    fun `global registry reuses scopes by ClassLoader identity`() {
        val firstLoader = EqualClassLoader()
        val secondLoader = EqualClassLoader()

        val firstReflector = Reflectors[firstLoader]

        assertSame(firstReflector, Reflectors[firstLoader])
        assertNotSame(firstReflector, Reflectors[secondLoader])
        assertSame(Reflectors.bootstrap, Reflectors[null])
        assertSame(Reflectors.system, ClassLoader.getSystemClassLoader().reflector())

        Reflectors.release(firstLoader)
        assertNotSame(firstReflector, Reflectors[firstLoader])
    }

    @Test
    fun `ClassLoader resolves classes and Class finds methods through the shared reflector`() {
        val loader = javaClass.classLoader
        val className = checkNotNull(Child::class.java.canonicalName)
        val childClass = loader.findClass(className)

        val inherited = childClass.findMethod("parentMessage", String::class.java)
        val declared = childClass.findDeclaredMethod("nullable", String::class.java)

        assertEquals("parent:value", inherited.call(Child.create(1), "value"))
        assertEquals("null", declared.call(Child.create(1), null))
        assertNull(childClass.findDeclaredMethodOrNull("parentMessage", String::class.java))
        assertNull(childClass.findMethodOrNull("doesNotExist"))
        assertNull(loader.findClassOrNull("one.yufz.reflectkit.DoesNotExist"))
        assertSame(
            declared,
            Reflectors[loader].findDeclaredMethod(Child::class.java, "nullable", String::class.java),
        )
    }

    @Test
    fun `class lookup supports primitives arrays descriptors and canonical nested names`() {
        assertSame(Int::class.javaPrimitiveType, reflector.findClass("int"))
        assertSame(Boolean::class.javaPrimitiveType, reflector.findClass("Z"))
        assertSame(Byte::class.javaPrimitiveType, reflector.findClass("B"))
        assertSame(Char::class.javaPrimitiveType, reflector.findClass("C"))
        assertSame(Short::class.javaPrimitiveType, reflector.findClass("S"))
        assertSame(Int::class.javaPrimitiveType, reflector.findClass("I"))
        assertSame(Long::class.javaPrimitiveType, reflector.findClass("J"))
        assertSame(Float::class.javaPrimitiveType, reflector.findClass("F"))
        assertSame(Double::class.javaPrimitiveType, reflector.findClass("D"))
        assertSame(Void.TYPE, reflector.findClass("V"))
        assertSame(Array<String>::class.java, reflector.findClass("java.lang.String[]"))
        assertSame(Array<IntArray>::class.java, reflector.findClass("int[][]"))
        assertSame(String::class.java, reflector.findClass("Ljava/lang/String;"))
        assertSame(String::class.java, Reflector.bootstrap().findClass("java.lang.String"))
        assertSame(Child::class.java, reflector.findClass(checkNotNull(Child::class.java.canonicalName)))
        assertNull(reflector.findClassOrNull("one.yufz.reflectkit.DoesNotExist"))
    }

    @Test
    fun `declared and superclass method lookup have distinct semantics`() {
        assertNull(reflector.findDeclaredMethodOrNull(Child::class.java, "parentMessage", String::class.java))

        val method = reflector.findMethod(Child::class.java, "parentMessage", String::class.java)
        val sameMethod = reflector.findMethod(Child::class.java, "parentMessage", String::class.java)

        assertSame(method, sameMethod)
        assertEquals("parent:value", method.call(Child.create(1), "value"))
    }

    @Test
    fun `method descriptors match parameters return types arrays and bridge methods`() {
        val child = Child.create(1)
        val childOwner = Child::class.java.ownerDescriptor()
        val genericChildOwner = GenericChild::class.java.ownerDescriptor()
        val inherited = reflector.findMethod("$childOwner->parentMessage(Ljava/lang/String;)Ljava/lang/String;")
        val arrays = javaClass.classLoader.findDeclaredMethod(
            "$childOwner->descriptorTarget([Ljava.lang.String;[Z)J",
        )
        val stringBridge = reflector.findDeclaredMethod("$genericChildOwner->bridged()Ljava/lang/String;")
        val objectBridge = reflector.findDeclaredMethod("$genericChildOwner->bridged()Ljava/lang/Object;")

        assertEquals("parent:value", inherited.call(child, "value"))
        assertEquals(3L, arrays.callAs<Long>(child, arrayOf("a", "b"), booleanArrayOf(true)))
        assertEquals(String::class.java, stringBridge.returnType)
        assertEquals(Any::class.java, objectBridge.returnType)
        assertNull(reflector.findMethodOrNull("$childOwner->parentMessage(Ljava/lang/String;)I"))
        assertNull(javaClass.classLoader.findDeclaredMethodOrNull(
            "$childOwner->parentMessage(Ljava/lang/String;)Ljava/lang/String;",
        ))
    }

    @Test
    fun `exact lookup does not guess between overloads and accepts null arguments`() {
        val child = Child.create(1)
        val numberMethod = reflector.findDeclaredMethod(Child::class.java, "overloaded", Number::class.java)
        val stringMethod = reflector.findDeclaredMethod(Child::class.java, "nullable", String::class.java)

        assertEquals("number:2", numberMethod.call(child, 2))
        assertEquals("null", stringMethod.call(child, null))
    }

    @Test
    fun `private constructor and inherited fields can be accessed`() {
        val constructor = reflector.findConstructor(Child::class.java, Int::class.javaPrimitiveType!!)
        val child = constructor.construct(7)
        val number = reflector.findDeclaredField(Child::class.java, "number")
        val parentValue = reflector.findField(Child::class.java, "parentValue")

        assertEquals(7, number.getValueAs<Int>(child))
        number.setValue(child, 8)
        assertEquals(8, number.getValueAs<Int>(child))
        assertEquals("parent", parentValue.getValueAs<String>(child))
    }

    @Test
    fun `complete constructor descriptors resolve private constructors`() {
        val childOwner = Child::class.java.ownerDescriptor()
        val constructor = javaClass.classLoader.findConstructor("$childOwner-><init>(I)V")
        val child = checkNotNull(constructor.construct(9))
        val number = reflector.findDeclaredField(Child::class.java, "number")

        assertEquals(9, number.getValueAs<Int>(child))
        assertSame(constructor, javaClass.classLoader.findConstructor("$childOwner-><init>(I)V"))
        assertNull(reflector.findConstructorOrNull("$childOwner-><init>(J)V"))
        assertThrows(IllegalArgumentException::class.java) {
            reflector.findConstructor("$childOwner-><init>(I)Ljava/lang/Object;")
        }
    }

    @Test
    fun `field descriptors select exact declared and inherited field types`() {
        val child = Child.create(7)
        val childOwner = Child::class.java.ownerDescriptor()
        val childField = reflector.findDeclaredField("$childOwner->shadowed:I")
        val parentField = javaClass.classLoader.findField("$childOwner->shadowed:Ljava.lang.String;")

        assertEquals(7, childField.getValueAs<Int>(child))
        assertEquals("parent-shadow", parentField.getValueAs<String>(child))
        assertNull(reflector.findDeclaredFieldOrNull("$childOwner->shadowed:Ljava/lang/String;"))
        assertNull(javaClass.classLoader.findFieldOrNull("$childOwner->shadowed:J"))
    }

    @Test
    fun `static field access is explicit`() {
        val field = reflector.findDeclaredField(Child::class.java, "staticValue")

        assertEquals("initial", field.getStaticValueAs<String>())
        field.setStaticValue("changed")
        assertEquals("changed", Child.staticValue)
        assertThrows(IllegalArgumentException::class.java) { field.getValue(Child.create(1)) }
    }

    @Test
    fun `instances can directly access inherited fields and exact-signature methods`() {
        val child = Child.create(7)

        assertEquals(7, child.getField("number"))
        child.setField("number", 8)
        val number: Int = child["number"]
        assertEquals(8, number)
        assertEquals("parent", child.getOrNull<String>("parentValue"))
        assertNull(child.getOrNull<Int>("parentValue"))

        assertEquals("parent:value", child.callMethod(
            "parentMessage",
            arrayOf(String::class.java),
            "value",
        ))
        assertEquals("ready", child.callMethod("ready"))
        assertThrows(NoSuchMethodException::class.java) {
            child.callMethod("overloaded", arrayOf(String::class.java), "value")
        }
    }

    @Test
    fun `runtime method lookup follows Xposed best-match rules`() {
        val target = RuntimeTarget()

        assertEquals("string:value", target.callMethod("reference", "value"))
        assertEquals("char-sequence:value", target.callMethod("reference", StringBuilder("value")))
        assertEquals("int:2", target.callMethod("numeric", 2))
        assertEquals("long:3", target.callMethod("widen", 3.toByte()))
        assertSame(
            reflector.findRuntimeMethod(RuntimeTarget::class.java, "reference", arrayOf("value")),
            reflector.findRuntimeMethod(RuntimeTarget::class.java, "reference", arrayOf("value")),
        )
    }

    @Test
    fun `runtime lookup accepts null references and excludes primitive nulls`() {
        val target = RuntimeTarget()

        val nullArgument: Array<Any?> = arrayOf(null)
        assertEquals("null", target.callMethod("nullable", *nullArgument))
        assertThrows(NoSuchMethodException::class.java) {
            target.callMethod("numeric", *nullArgument)
        }
    }

    @Test
    fun `runtime lookup does not expand varargs or select private superclass methods`() {
        val target = RuntimeTarget()

        assertThrows(NoSuchMethodException::class.java) {
            target.callMethod("join", "a", "b")
        }
        assertEquals("a,b", target.callMethod("join", arrayOf("a", "b")))
        assertThrows(NoSuchMethodException::class.java) {
            RuntimeChild().callMethod("privateParent", "value")
        }
    }

    @Test
    fun `runtime static calls constructors and bridges use the same matching rules`() {
        assertEquals(
            "static-char-sequence:value",
            RuntimeTarget::class.java.callStaticMethod("staticReference", StringBuilder("value")),
        )
        assertEquals("char-sequence:value", RuntimeConstructed::class.java.newInstance(StringBuilder("value")).value)
        assertEquals("int:2", RuntimeConstructed::class.java.newInstance(2).value)
        assertThrows(NoSuchMethodException::class.java) {
            RuntimeConstructed::class.java.newInstance("a", "b")
        }
        assertEquals("a,b", RuntimeConstructed::class.java.newInstance(arrayOf("a", "b")).value)
        assertEquals("runtime-child", RuntimeGenericChild().callMethod("value"))
    }

    @Test
    fun `class convenience extensions use exact signatures`() {
        val child = Child::class.java.newInstance(
            arrayOf(Int::class.javaPrimitiveType!!),
            9,
        )

        assertEquals(9, child.getField("number"))
        assertEquals("static:value", Child::class.java.callStaticMethod(
            "staticMessage",
            arrayOf(String::class.java),
            "value",
        ))
        assertEquals("static-ready", Child::class.java.callStaticMethod("staticReady"))
        assertThrows(IllegalArgumentException::class.java) {
            Child::class.java.callStaticMethod("ready")
        }
    }

    @Test
    fun `normal invocation preserves InvocationTargetException`() {
        val method = reflector.findDeclaredMethod(Child::class.java, "fail")

        val failure = assertThrows(InvocationTargetException::class.java) {
            method.call(Child.create(1))
        }
        assertEquals("failure", failure.targetException.message)
    }

    private open class Parent(
        private var parentValue: String,
    ) {
        private var shadowed: String = "parent-shadow"

        private fun parentMessage(value: String): String = "$parentValue:$value"
    }

    private class Child private constructor(
        private var number: Int,
    ) : Parent("parent") {
        private var shadowed: Int = number

        private fun overloaded(value: Int): String = "int:$value"

        private fun overloaded(value: Number): String = "number:$value"

        private fun nullable(value: String?): String = value ?: "null"

        private fun ready(): String = "ready"

        private fun descriptorTarget(values: Array<String>, flags: BooleanArray): Long =
            (values.size + flags.size).toLong()

        private fun fail(): Nothing = error("failure")

        companion object {
            @JvmField
            var staticValue: String = "initial"

            fun create(number: Int): Child = Child(number)

            @JvmStatic
            private fun staticMessage(value: String): String = "static:$value"

            @JvmStatic
            private fun staticReady(): String = "static-ready"
        }
    }

    private open class GenericParent<T> {
        open fun bridged(): T? = null
    }

    private class GenericChild : GenericParent<String>() {
        override fun bridged(): String = "child"
    }

    private class RuntimeTarget {
        private fun reference(value: CharSequence): String = "char-sequence:$value"

        private fun reference(value: String): String = "string:$value"

        private fun numeric(value: Int): String = "int:$value"

        private fun widen(value: Long): String = "long:$value"

        private fun nullable(value: Any?): String = "$value"

        private fun join(vararg values: String): String = values.joinToString(",")

        companion object {
            @JvmStatic
            private fun staticReference(value: CharSequence): String = "static-char-sequence:$value"
        }
    }

    private open class RuntimeParent {
        private fun privateParent(value: CharSequence): String = "parent:$value"
    }

    private class RuntimeChild : RuntimeParent()

    private class RuntimeConstructed private constructor(
        val value: String,
    ) {
        private constructor(value: CharSequence) : this("char-sequence:$value")

        private constructor(value: Int) : this("int:$value")

        private constructor(vararg values: String) : this(values.joinToString(","))
    }

    private open class RuntimeGenericParent<T> {
        open fun value(): T? = null
    }

    private class RuntimeGenericChild : RuntimeGenericParent<String>() {
        override fun value(): String = "runtime-child"
    }

    private fun Class<*>.ownerDescriptor(): String = "L${name.replace('.', '/')};"

    /** Deliberately value-equal so the registry test verifies identity-based keys. */
    private class EqualClassLoader : ClassLoader(null) {
        override fun equals(other: Any?): Boolean = other is EqualClassLoader

        override fun hashCode(): Int = 1
    }
}
