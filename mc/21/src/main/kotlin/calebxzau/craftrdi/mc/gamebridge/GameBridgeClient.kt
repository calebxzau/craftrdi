package calebxzau.craftrdi.mc.gamebridge

import calebxzau.craftrdi.shared.gamebridge.GameBridgeCodec
import calebxzau.craftrdi.shared.gamebridge.GameBridgeCommand
import calebxzau.craftrdi.shared.gamebridge.GameBridgeJson
import calebxzau.craftrdi.shared.gamebridge.GameBridgeMessageType
import calebxzau.craftrdi.shared.gamebridge.GameBridgeResult
import calebxzau.craftrdi.shared.gamebridge.GameBridgeStatus
import calebxzau.craftrdi.shared.gamebridge.GameBridgeCommandFailure
import calebxzau.craftrdi.shared.gamebridge.newGameBridgeRequestId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.slf4j.Logger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

interface GameBridgeClient : AutoCloseable {
    val connected: StateFlow<Boolean>

    fun <P, R> register(
        command: GameBridgeCommand<P, R>,
        handler: suspend (P) -> R,
    )

    suspend fun <P, R> request(
        command: GameBridgeCommand<P, R>,
        payload: P,
    ): GameBridgeResult<R>

    fun start()

    fun stop()
}

object GameBridge {
    @Volatile
    private var delegate: GameBridgeClient? = null

    internal fun install(client: GameBridgeClient) {
        delegate = client
    }

    internal fun clear() {
        delegate = null
    }

    suspend fun <P, R> request(
        command: GameBridgeCommand<P, R>,
        payload: P,
    ): GameBridgeResult<R> = delegate?.request(command, payload)
        ?: GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED, "Game Bridge is disabled")
}

class OkHttpGameBridgeClient(
    private val port: Int?,
    private val modpackId: String?,
    private val mainThread: (Runnable) -> Unit,
    private val logger: Logger,
    private val httpClient: OkHttpClient = OkHttpClient.Builder().build(),
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor(),
) : GameBridgeClient {
    private val mutableConnected = MutableStateFlow(false)
    private val socket = AtomicReference<WebSocket?>()
    private val handlers = ConcurrentHashMap<String, Handler>()
    private val pending = ConcurrentHashMap<String, PendingRequest>()
    private val outboundSlots = Semaphore(64)
    private val inboundSlots = Semaphore(64)
    private val stopped = AtomicBoolean(true)
    private var reconnectTask: ScheduledFuture<*>? = null

    override val connected: StateFlow<Boolean> = mutableConnected.asStateFlow()

    override fun <P, R> register(
        command: GameBridgeCommand<P, R>,
        handler: suspend (P) -> R,
    ) {
        handlers[command.commandName] = Handler { payload ->
            val decoded = GameBridgeJson.decodeFromJsonElement(command.payloadSerializer, payload)
            val result = handler(decoded)
            GameBridgeJson.encodeToJsonElement(command.resultSerializer, result)
        }
    }

    override suspend fun <P, R> request(
        command: GameBridgeCommand<P, R>,
        payload: P,
    ): GameBridgeResult<R> {
        val activeSocket = socket.get()
            ?: return GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED, "Game Bridge is disconnected")
        if (!outboundSlots.tryAcquire()) {
            return GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED, "Too many pending requests")
        }
        val id = newGameBridgeRequestId()
        return suspendCancellableCoroutine { continuation ->
            @Suppress("UNCHECKED_CAST")
            val pendingRequest = PendingRequest(
                continuation = continuation as Continuation<GameBridgeResult<Any?>>,
                decode = { envelope ->
                    @Suppress("UNCHECKED_CAST")
                    GameBridgeCodec.decodeResult(command, envelope) as GameBridgeResult<Any?>
                },
            )
            pending[id] = pendingRequest
            continuation.invokeOnCancellation {
                if (pending.remove(id, pendingRequest)) {
                    outboundSlots.release()
                    pendingRequest.timeout?.cancel(false)
                }
            }
            if (!activeSocket.send(GameBridgeCodec.encodeRequest(id, command, payload))) {
                if (pending.remove(id, pendingRequest)) {
                    outboundSlots.release()
                    continuation.resumeWith(Result.success(GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED)))
                }
                return@suspendCancellableCoroutine
            }
            pendingRequest.timeout = scheduler.schedule({
                if (pending.remove(id, pendingRequest)) {
                    outboundSlots.release()
                    continuation.resumeWith(Result.success(GameBridgeResult.Failed(GameBridgeStatus.TIMEOUT)))
                }
            }, 5, TimeUnit.SECONDS)
        }
    }

    override fun start() {
        if (port == null || port !in 1..65535 || modpackId.isNullOrBlank()) {
            logger.info("CraftRDI Game Bridge disabled: missing or invalid JVM properties")
            return
        }
        if (!stopped.compareAndSet(true, false)) return
        connect()
        reconnectTask = scheduler.scheduleAtFixedRate({ connect() }, 5, 5, TimeUnit.SECONDS)
    }

    override fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        reconnectTask?.cancel(false)
        reconnectTask = null
        socket.getAndSet(null)?.close(1000, "Game Bridge stopped")
        mutableConnected.value = false
        failPending()
        scheduler.shutdownNow()
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
    }

    override fun close() = stop()

    private fun connect() {
        if (stopped.get() || socket.get() != null) return
        val request = Request.Builder()
            .url("ws://127.0.0.1:$port/game/$modpackId")
            .build()
        httpClient.newWebSocket(request, listener)
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket.set(webSocket)
            mutableConnected.value = true
            logger.info("CraftRDI Game Bridge connected")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            receive(text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            webSocket.close(1003, "Text frames are required")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (socket.compareAndSet(webSocket, null)) {
                mutableConnected.value = false
                failPending()
                logger.warn("CraftRDI Game Bridge connection failed", t)
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (socket.compareAndSet(webSocket, null)) {
                mutableConnected.value = false
                failPending()
                logger.info("CraftRDI Game Bridge disconnected: $reason")
            }
        }
    }

    private fun receive(text: String) {
        val envelope = try {
            GameBridgeCodec.decodeEnvelope(text)
        } catch (error: Throwable) {
            logger.warn("Invalid CraftRDI Game Bridge JSON", error)
            socket.get()?.close(1003, "Invalid Game Bridge message")
            return
        }
        when (envelope.type) {
            GameBridgeMessageType.RESPONSE -> receiveResponse(envelope)
            GameBridgeMessageType.REQUEST -> receiveRequest(envelope)
        }
    }

    private fun receiveResponse(envelope: calebxzau.craftrdi.shared.gamebridge.GameBridgeWireEnvelope) {
        val request = pending.remove(envelope.id)
        if (request == null) {
            logger.debug("Ignoring unknown late Game Bridge response id=${envelope.id}")
            return
        }
        outboundSlots.release()
        request.timeout?.cancel(false)
        val result = runCatching { request.decode(envelope) }
            .getOrElse {
                logger.warn("Invalid Game Bridge response id=${envelope.id}", it)
                GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED)
            }
        request.continuation.resumeWith(Result.success(result))
    }

    private fun receiveRequest(envelope: calebxzau.craftrdi.shared.gamebridge.GameBridgeWireEnvelope) {
        if (!inboundSlots.tryAcquire()) {
            socket.get()?.send(GameBridgeCodec.encodeFailure(envelope.id, GameBridgeStatus.COMMAND_FAILED, "Too many in-flight requests"))
            return
        }
        val handler = handlers[envelope.command!!]
        if (handler == null) {
            inboundSlots.release()
            logger.warn("Unknown CraftRDI Game Bridge command=${envelope.command}")
            socket.get()?.send(GameBridgeCodec.encodeFailure(envelope.id, GameBridgeStatus.UNKNOWN_COMMAND))
            return
        }
        val completed = AtomicBoolean(false)
        val timeout = scheduler.schedule({
            if (completed.compareAndSet(false, true)) {
                socket.get()?.send(GameBridgeCodec.encodeFailure(envelope.id, GameBridgeStatus.TIMEOUT))
                inboundSlots.release()
            }
        }, 4, TimeUnit.SECONDS)
        mainThread(Runnable {
            val invocation: suspend () -> JsonElement = { handler.invoke(envelope.payload!!) }
            invocation.startCoroutine(object : Continuation<JsonElement> {
                override val context = EmptyCoroutineContext

                override fun resumeWith(result: Result<JsonElement>) {
                    timeout.cancel(false)
                    if (!completed.compareAndSet(false, true)) return
                    val response = result.fold(
                        onSuccess = { GameBridgeCodec.encodeSuccessElement(envelope.id, it) },
                        onFailure = { error ->
                            if (error is SerializationException) {
                                logger.warn("Invalid CraftRDI Game Bridge payload", error)
                            } else {
                                logger.error("CraftRDI Game Bridge handler failed", error)
                            }
                            GameBridgeCodec.encodeFailure(
                                envelope.id,
                                if (error is SerializationException) {
                                    GameBridgeStatus.INVALID_PAYLOAD
                                } else {
                                    GameBridgeStatus.COMMAND_FAILED
                                },
                                when {
                                    error is SerializationException -> null
                                    error is GameBridgeCommandFailure -> error.message
                                    else -> "Command failed"
                                },
                            )
                        },
                    )
                    socket.get()?.send(response)
                    inboundSlots.release()
                }
            })
        })
    }

    private fun failPending() {
        val failure = GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED, "Connection closed")
        pending.forEach { (id, request) ->
            if (pending.remove(id, request)) {
                outboundSlots.release()
                request.timeout?.cancel(false)
                request.continuation.resumeWith(Result.success(failure))
            }
        }
    }

    private fun interface Handler {
        suspend fun invoke(payload: JsonElement): JsonElement
    }

    private class PendingRequest(
        val continuation: Continuation<GameBridgeResult<Any?>>,
        val decode: (calebxzau.craftrdi.shared.gamebridge.GameBridgeWireEnvelope) -> GameBridgeResult<Any?>,
    ) {
        var timeout: ScheduledFuture<*>? = null
    }
}
