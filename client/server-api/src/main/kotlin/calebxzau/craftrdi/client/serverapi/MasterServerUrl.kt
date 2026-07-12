package calebxzau.craftrdi.client.serverapi

import java.net.URI

data class MasterServerUrl private constructor(
    val value: String
) {
    companion object {
        const val PROPERTY_NAME = "rdi.master.url"
        const val DEFAULT_VALUE = "http://127.0.0.1:65100"

        fun resolve(
            propertyValue: String? = System.getProperty(PROPERTY_NAME)
        ): MasterServerUrlResolution {
            val value = propertyValue?.trim()?.takeIf(String::isNotEmpty) ?: DEFAULT_VALUE
            val normalized = value.trimEnd('/')
            val uri = runCatching { URI(normalized) }.getOrNull()
            val valid = uri != null &&
                uri.scheme?.lowercase() in setOf("http", "https") &&
                !uri.host.isNullOrBlank() &&
                (uri.port == -1 || uri.port in 1..65535) &&
                uri.rawUserInfo == null &&
                uri.rawQuery == null &&
                uri.rawFragment == null

            return if (valid) {
                MasterServerUrlResolution.Valid(MasterServerUrl(normalized))
            } else {
                MasterServerUrlResolution.Invalid(value)
            }
        }
    }
}

sealed interface MasterServerUrlResolution {
    data class Valid(val url: MasterServerUrl) : MasterServerUrlResolution
    data class Invalid(val value: String) : MasterServerUrlResolution
}
