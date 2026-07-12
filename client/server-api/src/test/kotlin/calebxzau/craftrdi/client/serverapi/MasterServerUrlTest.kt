package calebxzau.craftrdi.client.serverapi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class MasterServerUrlTest {
    @Test
    fun usesDefaultWhenPropertyIsMissingOrBlank() {
        val missing = assertIs<MasterServerUrlResolution.Valid>(MasterServerUrl.resolve(null))
        val blank = assertIs<MasterServerUrlResolution.Valid>(MasterServerUrl.resolve("  "))

        assertEquals(MasterServerUrl.DEFAULT_VALUE, missing.url.value)
        assertEquals(MasterServerUrl.DEFAULT_VALUE, blank.url.value)
    }

    @Test
    fun acceptsHttpOverrideAndRemovesTrailingSlash() {
        val result = assertIs<MasterServerUrlResolution.Valid>(
            MasterServerUrl.resolve(" https://master.example.com/api/ ")
        )

        assertEquals("https://master.example.com/api", result.url.value)
    }

    @Test
    fun rejectsInvalidOrUnsupportedUrls() {
        assertIs<MasterServerUrlResolution.Invalid>(MasterServerUrl.resolve("master.example.com"))
        assertIs<MasterServerUrlResolution.Invalid>(MasterServerUrl.resolve("ftp://master.example.com"))
        assertIs<MasterServerUrlResolution.Invalid>(MasterServerUrl.resolve("http://localhost:99999"))
        assertIs<MasterServerUrlResolution.Invalid>(
            MasterServerUrl.resolve("https://master.example.com?environment=test")
        )
    }
}
