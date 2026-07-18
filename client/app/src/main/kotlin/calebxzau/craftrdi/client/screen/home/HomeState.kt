package calebxzau.craftrdi.client.screen.home

import calebxzau.craftrdi.client.game.Modpack

data class HomeModpackItem(
    val modpack: Modpack,
    val playCount: Int = 0,
    val playDurationSeconds: Long = 0
)

data class HomeState(
    val modpacks: List<HomeModpackItem> = emptyList(),
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false
)
