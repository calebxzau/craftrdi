package calebxzau.craftrdi.client.screen.settings

import calebxzau.craftrdi.client.config.AppConfig
import calebxzau.craftrdi.client.config.AppConfigRepository
import calebxzau.craftrdi.client.config.AppConfigWriter
import calebxzau.craftrdi.client.config.ProxyConfig
import calebxzau.craftrdi.client.config.ProxyMode
import calebxzau.craftrdi.client.network.ProxySettingsRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @Test
    fun changingAndSavingSettingsClearsDirtyStateAndUpdatesProxyRuntime() = runViewModelTest {
        val saved = mutableListOf<AppConfig>()
        val runtime = FakeProxyRuntime()
        val viewModel = SettingsViewModel(
            configRepository = AppConfigRepository(
                AppConfig(),
                AppConfigWriter { saved += it },
            ),
            proxyRuntime = runtime,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        viewModel.onPreferMcMirrorChanged(false)
        viewModel.onProxyModeChanged(ProxyMode.CUSTOM)
        viewModel.onProxyHostChanged(" proxy.example.com ")
        viewModel.onProxyPortChanged("3128")
        viewModel.onProxyUsernameChanged(" player ")
        viewModel.onProxyPasswordChanged("secret")
        assertTrue(viewModel.state.value.isDirty)

        viewModel.save()
        advanceUntilIdle()

        val network = saved.single().network
        assertFalse(viewModel.state.value.isDirty)
        assertEquals("proxy.example.com", network.proxy.host)
        assertEquals("player", network.proxy.username)
        assertEquals(network.proxy, runtime.updated.single())
        assertEquals(SettingsEvent.Saved, viewModel.events.first())
    }

    @Test
    fun invalidCustomProxyShowsInlineErrorsWithoutSaving() = runViewModelTest {
        val saved = mutableListOf<AppConfig>()
        val viewModel = SettingsViewModel(
            configRepository = AppConfigRepository(AppConfig(), AppConfigWriter { saved += it }),
            proxyRuntime = FakeProxyRuntime(),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        viewModel.onProxyModeChanged(ProxyMode.CUSTOM)
        viewModel.onProxyHostChanged("")
        viewModel.onProxyPortChanged("70000")

        viewModel.save()

        assertEquals("请输入代理主机", viewModel.state.value.proxyHostError)
        assertEquals("代理端口必须在1-65535之间", viewModel.state.value.proxyPortError)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun switchingModesKeepsCustomProxyFields() {
        val viewModel = SettingsViewModel(
            configRepository = AppConfigRepository(AppConfig()),
            proxyRuntime = FakeProxyRuntime(),
        )
        viewModel.onProxyModeChanged(ProxyMode.CUSTOM)
        viewModel.onProxyHostChanged("proxy.example.com")
        viewModel.onProxyUsernameChanged("player")

        viewModel.onProxyModeChanged(ProxyMode.SYSTEM)

        assertEquals("proxy.example.com", viewModel.state.value.proxyHost)
        assertEquals("player", viewModel.state.value.proxyUsername)
    }

    @Test
    fun saveFailureKeepsDirtyStateAndReportsFailure() = runViewModelTest {
        val viewModel = SettingsViewModel(
            configRepository = AppConfigRepository(
                AppConfig(),
                AppConfigWriter { error("disk failed") },
            ),
            proxyRuntime = FakeProxyRuntime(),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        viewModel.onPreferModMirrorChanged(false)

        viewModel.save()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.isDirty)
        assertFalse(viewModel.state.value.isSaving)
        assertEquals(
            SettingsEvent.Message("保存失败：disk failed"),
            viewModel.events.first(),
        )
    }

    private fun runViewModelTest(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class FakeProxyRuntime : ProxySettingsRuntime {
        val updated = mutableListOf<ProxyConfig>()

        override fun update(config: ProxyConfig) {
            updated += config
        }
    }
}
