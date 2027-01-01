package one.yufz.hmspush.hook.hms.nm.direct

import one.yufz.hmspush.common.API_VERSION
import one.yufz.hmspush.common.model.PrefsModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsModelContractTest {

    @Test
    fun defaultPrefsModelHasDirectOpenActivityDisabledByDefault() {
        val defaults = PrefsModel()
        assertFalse(defaults.disableSignature)
        assertTrue(defaults.groupMessageById)
        assertFalse(defaults.useCustomIcon)
        assertTrue(defaults.tintIconColor)
        assertFalse(defaults.keepAlive)
        assertFalse(defaults.hideAppIcon)
        assertFalse(defaults.directOpenActivity)
    }

    @Test
    fun contentPropertiesReflectivelyReadsAndWritesDirectOpenActivity() {
        val noArgCtor = PrefsModel::class.java.getConstructor()
        val instance = noArgCtor.newInstance()
        val prop = PrefsModel.PROPERTIES.properties["directOpenActivity"]

        assertNotNull(prop)
        assertEquals(Boolean::class, prop!!.type)
        assertFalse(prop.nullable)
        assertEquals(false, prop.get(instance))

        prop.set(instance, true)
        assertTrue(instance.directOpenActivity)
        assertEquals(true, prop.get(instance))
    }

    @Test
    fun contentPropertiesCoversAllDeclaredPrefsFields() {
        val expectedKeys = setOf(
            "disableSignature",
            "groupMessageById",
            "useCustomIcon",
            "tintIconColor",
            "keepAlive",
            "hideAppIcon",
            "directOpenActivity",
        )
        assertEquals(expectedKeys, PrefsModel.PROPERTIES.properties.keys)
    }

    @Test
    fun apiVersionBumpedForCrossProcessPrefsContractChange() {
        assertEquals(3, API_VERSION)
    }
}
