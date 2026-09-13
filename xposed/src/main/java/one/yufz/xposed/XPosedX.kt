package one.yufz.xposed

import android.util.Log
import de.robv.android.xposed.XposedBridge
import one.yufz.reflectkit.callMethod as reflectCallMethod
import one.yufz.reflectkit.callStaticMethod as reflectCallStaticMethod
import one.yufz.reflectkit.findClass as reflectFindClass
import one.yufz.reflectkit.findField as reflectFindField
import one.yufz.reflectkit.findMethod
import one.yufz.reflectkit.newInstance as reflectNewInstance
import one.yufz.reflectkit.Reflectors
import one.yufz.xposedkit.hook as hookWithKit
import java.lang.reflect.Member
import java.lang.reflect.Method

typealias HookCallback = one.yufz.xposedkit.HookCallback
typealias HookContext = one.yufz.xposedkit.HookContext
typealias HookParam = one.yufz.xposedkit.HookParam
typealias HookHandle = one.yufz.xposedkit.HookHandle

/** Framework-independent sink used by module code that needs Xposed-style logging. */
fun interface XposedLogSink {
    fun log(priority: Int, tag: String, message: String, throwable: Throwable?)
}

/**
 * Keeps logging out of shared hook callbacks, whose backend can be legacy Xposed or libxposed.
 * Each framework entry installs its own sink before any hooks are registered.
 */
object XposedLogging {
    private val androidLogSink = XposedLogSink { priority, tag, message, throwable ->
        if (throwable == null) {
            Log.println(priority, tag, message)
        } else {
            Log.println(priority, tag, "$message\n${Log.getStackTraceString(throwable)}")
        }
    }

    @Volatile
    private var sink: XposedLogSink = androidLogSink

    fun initialize(sink: XposedLogSink) {
        this.sink = sink
    }

    fun log(priority: Int, tag: String, message: String, throwable: Throwable? = null) {
        sink.log(priority, tag, message, throwable)
    }
}

/** Calls an instance method using legacy Xposed best-match rules. */
fun Any.callMethod(methodName: String, vararg args: Any): Any? =
    reflectCallMethod(methodName, *args)

/** Calls a static method using legacy Xposed best-match rules. */
fun Class<*>.callStaticMethod(methodName: String, vararg args: Any): Any? =
    reflectCallStaticMethod(methodName, *args)

fun Class<*>.hookMethod(methodName: String, vararg parameterTypes: Class<*>, callback: HookCallback) =
    findMethod(methodName, *parameterTypes).hookWithKit(callback = callback)

fun Class<*>.hookConstructor(vararg parameterTypes: Class<*>, callback: HookCallback) =
    Reflectors[classLoader].findConstructor(this, *parameterTypes).hookWithKit(callback = callback)

fun Class<*>.hookAllConstructor(callback: HookCallback) =
    declaredConstructors.mapTo(linkedSetOf()) { it.hookWithKit(callback = callback) }

fun hookMethod(className: String, classLoader: ClassLoader, methodName: String, vararg parameterTypes: Class<*>, callback: HookCallback) =
    classLoader.findClass(className).hookMethod(methodName, *parameterTypes, callback = callback)

fun Method.hook(callback: HookCallback): HookHandle = hookWithKit(callback = callback)

fun Class<*>.hookAllMethods(methodName: String, callback: HookCallback) =
    declaredMethods
        .asSequence()
        .filter { it.name == methodName }
        .map { it.hookWithKit(callback = callback) }
        .toCollection(linkedSetOf())

/** Calls a constructor using legacy Xposed best-match rules. */
fun Class<*>.newInstance(vararg args: Any): Any = reflectNewInstance(*args)

fun ClassLoader.findClass(className: String): Class<*> = reflectFindClass(className)

inline operator fun <reified T> Any.get(name: String): T = getField(name, T::class.java)!!

inline operator fun <reified T> Any.set(name: String, value: T?) = setField(name, value, T::class.java)

fun <T> Any.getField(name: String, fieldClazz: Class<T>): T? {
    val obj = if (this is Class<*>) null else this
    val thisClass = if (this is Class<*>) this else this.javaClass
    val field = findField(thisClass, name)

    val value = when (fieldClazz) {
        Boolean::class.java -> field.getBoolean(obj)
        Byte::class.java -> field.getByte(obj)
        Char::class.java -> field.getChar(obj)
        Double::class.java -> field.getDouble(obj)
        Float::class.java -> field.getFloat(obj)
        Int::class.java -> field.getInt(obj)
        Long::class.java -> field.getLong(obj)
        Short::class.java -> field.getShort(obj)
        else -> field.get(obj)
    }
    return value as? T?
}

fun <T> Any.setField(name: String, value: T?, fieldClass: Class<T>) {
    val obj = if (this is Class<*>) null else this
    val thisClass = if (this is Class<*>) this else this.javaClass

    val field = findField(thisClass, name).apply {
        isAccessible = true
    }
    when (fieldClass) {
        Boolean::class.java -> field.setBoolean(obj, value as Boolean)
        Byte::class.java -> field.setByte(obj, value as Byte)
        Char::class.java -> field.setChar(obj, value as Char)
        Double::class.java -> field.setDouble(obj, value as Double)
        Float::class.java -> field.setFloat(obj, value as Float)
        Int::class.java -> field.setInt(obj, value as Int)
        Long::class.java -> field.setLong(obj, value as Long)
        Short::class.java -> field.setShort(obj, value as Short)
        else -> field.set(obj, value as T)
    }
}

private fun findField(clazz: Class<*>, fieldName: String) = clazz.reflectFindField(fieldName)


private val method_deoptimizeMethod = try {
    XposedBridge::class.java.getDeclaredMethod("deoptimizeMethod", Member::class.java)
} catch (e: NoSuchMethodException) {
    null
}
fun Method.deoptimizeMethod() = method_deoptimizeMethod?.invoke(null, this)
