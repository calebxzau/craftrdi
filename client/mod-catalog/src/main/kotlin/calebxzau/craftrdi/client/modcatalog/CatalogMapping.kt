package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.shared.model.ModLoader
import java.time.Instant

internal fun String?.toCatalogInstant(platform: ModPlatform): Instant {
    val value = this?.trim()?.takeIf(String::isNotBlank)
        ?: throw ModCatalogException.InvalidResponse(platform)
    return try {
        Instant.parse(value)
    } catch (cause: Exception) {
        throw ModCatalogException.InvalidResponse(platform, cause)
    }
}

internal fun String.toSupportedModLoader(): ModLoader? = when (trim().lowercase()) {
    "forge" -> ModLoader.forge
    "neoforge" -> ModLoader.neoforge
    "cleanroom" -> ModLoader.cleanroom
    else -> null
}
