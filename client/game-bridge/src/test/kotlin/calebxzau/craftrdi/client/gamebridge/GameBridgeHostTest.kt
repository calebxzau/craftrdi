package calebxzau.craftrdi.client.gamebridge

import calebxzau.craftrdi.shared.gamebridge.GameBridgeCodec
import calebxzau.craftrdi.shared.gamebridge.GameBridgeResult
import calebxzau.craftrdi.shared.gamebridge.ScreenGet
import calebxzau.craftrdi.shared.gamebridge.ScreenGetResult
import calebxzau.craftrdi.shared.gamebridge.WindowShow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

class GameBridgeHostTest {
    @Test
    fun realLoopbackClientAndHostExchangeTypedRequests() = runBlocking {
        val host = DefaultGameBridgeHost(windowController = WindowController { true }, preferredPort = 0)
        host.register(WindowShow) { Unit }
        host.start()
        val modpackId = Uuid.generateV7().toJavaUuid()
        val lease = host.allow(modpackId)
        val client = OkHttpClient()
        val opened = CompletableDeferred<Unit>()
        val clientRequestId = "client-request"
        val clientRequestResult = CompletableDeferred<GameBridgeResult<Unit>>()
        val socket = client.newWebSocket(
            Request.Builder().url("ws://127.0.0.1:${host.port}/game/$modpackId").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    opened.complete(Unit)
                    webSocket.send(GameBridgeCodec.encodeRequest(clientRequestId, WindowShow, Unit))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val envelope = GameBridgeCodec.decodeEnvelope(text)
                    if (envelope.type == calebxzau.craftrdi.shared.gamebridge.GameBridgeMessageType.REQUEST) {
                        webSocket.send(GameBridgeCodec.encodeSuccess(envelope.id, ScreenGet, ScreenGetResult("TitleScreen")))
                    } else if (envelope.id == clientRequestId) {
                        clientRequestResult.complete(GameBridgeCodec.decodeResult(WindowShow, envelope))
                    }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) = Unit
            },
        )
        try {
            withTimeout(5_000) { opened.await() }
            assertEquals(GameBridgeResult.Ok(Unit), withTimeout(5_000) { clientRequestResult.await() })

            val appToGame = host.request(modpackId, ScreenGet, Unit)
            assertEquals(GameBridgeResult.Ok(ScreenGetResult("TitleScreen")), appToGame)

            assertEquals(setOf(modpackId), host.connectedModpacks.value)
        } finally {
            lease.close()
            host.close()
            socket.close(1000, "test")
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
    }
}
