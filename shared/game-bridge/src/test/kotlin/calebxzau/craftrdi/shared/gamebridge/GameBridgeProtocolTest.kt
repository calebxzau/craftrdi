package calebxzau.craftrdi.shared.gamebridge

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs

class GameBridgeProtocolTest {
    @Test
    fun commandNamesUseObjectSimpleNames() {
        assertEquals("ScreenGet", ScreenGet.commandName)
        assertEquals("WindowShow", WindowShow.commandName)
    }

    @Test
    fun unitPayloadAndResultUseEmptyObjects() {
        val request = GameBridgeCodec.encodeRequest("request", WindowShow, Unit)
        val response = GameBridgeCodec.encodeSuccess("request", WindowShow, Unit)

        assertContains(request, "\"payload\":{}")
        assertContains(response, "\"result\":{}")
        assertFalse(response.contains("\"message\""))
    }

    @Test
    fun screenResultKeepsExplicitNull() {
        val response = GameBridgeCodec.encodeSuccess("request", ScreenGet, ScreenGetResult(null))

        assertContains(response, "\"className\":null")
        assertIs<GameBridgeResult.Ok<ScreenGetResult>>(
            GameBridgeCodec.decodeResult(ScreenGet, GameBridgeCodec.decodeEnvelope(response)),
        )
    }

    @Test
    fun failedResponsesOmitResultAndUseUppercaseStatus() {
        val response = GameBridgeCodec.encodeFailure("request", GameBridgeStatus.COMMAND_FAILED, "failed")

        assertContains(response, "\"status\":\"COMMAND_FAILED\"")
        assertContains(response, "\"message\":\"failed\"")
        assertFalse(response.contains("\"result\""))
    }

    @Test
    fun failedOkStatusIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            GameBridgeResult.Failed(GameBridgeStatus.OK)
        }
    }

    @Test
    fun strictJsonRejectsUnknownFields() {
        assertFailsWith<Throwable> {
            GameBridgeCodec.decodeEnvelope(
                """
                {"type":"REQUEST","id":"request","command":"WindowShow","payload":{},"extra":true}
                """.trimIndent(),
            )
        }
    }
}
