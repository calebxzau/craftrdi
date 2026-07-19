package calebxzau.craftrdi.client.screen.mods

import calebxzau.craftrdi.client.modpack.DeclaredMod
import calebxzau.craftrdi.client.modpack.LocalModFile
import calebxzau.craftrdi.client.modpack.ManagedModFile
import calebxzau.craftrdi.client.modpack.ModJarMetadata
import calebxzau.craftrdi.client.modcatalog.ModPlatform
import calebxzau.craftrdi.client.modcatalog.ModProject
import calebxzau.craftrdi.client.modcatalog.ModProjectRef
import calebxzau.craftrdi.client.modcatalog.UnifiedModProject
import java.nio.file.Path
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class ModpackModStateTest {
    @Test
    fun filtersDisabledModsAndSearchesDeclaredModIds() {
        val enabled = managed("enabled.jar", true, "alpha")
        val disabled = managed("disabled.jar.disabled", false, "beta")

        val disabledState = ModpackModState(
            files = listOf(enabled, disabled),
            statusFilter = ModStatusFilter.DISABLED,
            localLoading = false
        )
        val searchedState = disabledState.copy(
            statusFilter = ModStatusFilter.ALL,
            localQuery = "alpha"
        )

        assertEquals(listOf(disabled), disabledState.visibleFiles)
        assertEquals(listOf(enabled), searchedState.visibleFiles)
    }

    @Test
    fun searchesLocalizedModByOriginalPlatformName() {
        val platformProject = ModProject(
            ref = ModProjectRef(ModPlatform.MODRINTH, "fabric-api"),
            slug = "fabric-api",
            name = "Fabric API",
            summary = "",
            iconUrl = null,
            downloadCount = 1,
            updatedAt = Instant.EPOCH
        )
        val localized = managed("api.jar", true, "fabric_api").copy(
            project = UnifiedModProject(
                preferred = platformProject,
                projects = listOf(platformProject),
                nameOverride = "基础接口"
            )
        )

        val state = ModpackModState(files = listOf(localized), localQuery = "fabric api")

        assertEquals(listOf(localized), state.visibleFiles)
    }

    @Test
    fun showsPartialDataWarningForCurrentTabOnly() {
        val manageState = ModpackModState(
            selectedTab = ModPageTab.MANAGE,
            managePartialOnlineData = true,
            downloadPartialOnlineData = false
        )
        val downloadState = manageState.copy(selectedTab = ModPageTab.DOWNLOAD)

        assertEquals(true, manageState.partialOnlineData)
        assertEquals(false, downloadState.partialOnlineData)
    }

    private fun managed(fileName: String, enabled: Boolean, modId: String) = ManagedModFile(
        local = LocalModFile(
            path = Path.of(fileName),
            fileName = fileName,
            enabled = enabled,
            size = 1,
            modifiedAt = 1,
            metadata = ModJarMetadata(listOf(DeclaredMod(modId, modId, "1")), "mods.toml")
        )
    )
}
