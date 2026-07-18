package calebxzau.craftrdi.client.modcatalog

sealed class ModCatalogException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause) {
    class PlatformUnavailable(
        val platform: ModPlatform
    ) : ModCatalogException("$platform is not configured")

    class Unauthorized(
        val platform: ModPlatform
    ) : ModCatalogException("$platform rejected the configured credentials")

    class RateLimited(
        val platform: ModPlatform,
        val retryAfterMillis: Long?
    ) : ModCatalogException("$platform rate limit exceeded")

    class NetworkFailure(
        val platform: ModPlatform,
        cause: Throwable
    ) : ModCatalogException("$platform request failed", cause)

    class InvalidResponse(
        val platform: ModPlatform,
        cause: Throwable? = null
    ) : ModCatalogException("$platform returned an invalid response", cause)

    class DownloadUnavailable(
        val file: ModFileRef
    ) : ModCatalogException("No direct download is available for $file")

    class AllPlatformsFailed(
        val failures: Map<ModPlatform, ModCatalogException>
    ) : ModCatalogException("All requested mod platforms failed")
}
