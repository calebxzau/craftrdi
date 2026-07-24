package calebxzau.craftrdi.client.game

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GameBridgeRuntimeClasspathTest {
    @Test
    fun includesKotlinRuntimeOnlyWhenRequested() {
        val bridgeOnly = GameBridgeRuntimeClasspath.resolve(includeKotlinRuntime = false)
        val withKotlin = GameBridgeRuntimeClasspath.resolve(includeKotlinRuntime = true)

        assertEquals(2, bridgeOnly.size)
        assertTrue(withKotlin.size > bridgeOnly.size)
        assertTrue(withKotlin.any { it.fileName.toString().startsWith("kotlin-stdlib-") })
        assertTrue(withKotlin.any { it.fileName.toString().startsWith("kotlinx-coroutines-core-") })
        assertTrue(withKotlin.any { it.fileName.toString().startsWith("kotlinx-serialization-core-") })
        assertTrue(withKotlin.any { it.fileName.toString().startsWith("kotlinx-serialization-json-") })
    }
}
