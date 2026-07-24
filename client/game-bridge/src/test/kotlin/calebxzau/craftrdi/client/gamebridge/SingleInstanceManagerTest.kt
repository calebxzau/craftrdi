package calebxzau.craftrdi.client.gamebridge

import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SingleInstanceManagerTest {
    @Test
    fun secondProcessCannotOverrideTheLockWithRuntimeMetadata() {
        val directory = createTempDirectory("craftrdi-single-instance")
        val first = SingleInstanceManager(directory)
        val second = SingleInstanceManager(directory)
        try {
            assertIs<SingleInstanceStartup.Acquired>(first.acquireOrActivate())
            first.writeRuntime(56565)

            val startup = second.acquireOrActivate()

            assertIs<SingleInstanceStartup.ActivationFailed>(startup)
            assertEquals("无法激活正在运行的CraftRDI窗口", startup.reason)
        } finally {
            second.close()
            first.close()
        }
    }
}
