package calebxzau.craftrdi.client.gamebridge

import calebxzau.craftrdi.shared.gamebridge.GameBridgeCodec
import calebxzau.craftrdi.shared.gamebridge.GameBridgeCommand
import calebxzau.craftrdi.shared.gamebridge.GameBridgeJson
import calebxzau.craftrdi.shared.gamebridge.GameBridgeMessageType
import calebxzau.craftrdi.shared.gamebridge.GameBridgeCommandFailure
import calebxzau.craftrdi.shared.gamebridge.GameBridgeResult
import calebxzau.craftrdi.shared.gamebridge.GameBridgeStatus
import calebxzau.craftrdi.shared.gamebridge.newGameBridgeRequestId
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import java.awt.Frame as AwtFrame
import java.awt.Window
import java.net.BindException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.swing.Swing

interface GameBridgeHost : AutoCloseable {
    val port: Int
    val connectedModpacks: StateFlow<Set<UUID>>

    fun start()

    fun allow(modpackId: UUID): GameBridgeLease

    fun <P, R> register(
        command: GameBridgeCommand<P, R>,
        handler: suspend (P) -> R,
    )

    suspend fun <P, R> request(
        modpackId: UUID,
        command: GameBridgeCommand<P, R>,
        payload: P,
    ): GameBridgeResult<R>
}

interface GameBridgeLease : AutoCloseable {
    val modpackId: UUID
}

fun interface WindowController {
    suspend fun show(): Boolean
}

class DefaultGameBridgeHost(
    private val windowController: WindowController,
    private val host: String = "127.0.0.1",
    private val preferredPort: Int = DEFAULT_PORT,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val logger: io.github.oshai.kotlinlogging.KLogger = KotlinLogging.logger {},
) : GameBridgeHost {
    private val handlers = ConcurrentHashMap<String, suspend (JsonElement) -> JsonElement>()
    private val leases = ConcurrentHashMap<String, LeaseState>()
    private val mutableConnectedModpacks = MutableStateFlow<Set<UUID>>(emptySet())
    private val engineRef = AtomicReference<EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>?>()
    private val closed = AtomicBoolean(false)

    @Volatile
    override var port: Int = 0
        private set

    override val connectedModpacks: StateFlow<Set<UUID>> = mutableConnectedModpacks.asStateFlow()

    override fun start() {
        check(!closed.get()) { "Game Bridge host is closed" }
        check(engineRef.get() == null) { "Game Bridge host is already started" }
        val engine = tryStart(preferredPort)
            ?: tryStart(0)
            ?: error("Unable to start the Game Bridge host on a random port")
        engineRef.set(engine)
        port = runBlocking { engine.engine.resolvedConnectors().first().port }
        logger.info { "Game Bridge host listening on $host:$port" }
    }

    override fun allow(modpackId: UUID): GameBridgeLease {
        check(!closed.get()) { "Game Bridge host is closed" }
        val key = modpackId.toString()
        leases.remove(key)?.connection?.getAndSet(null)?.closeLater()
        val state = LeaseState(modpackId)
        leases[key] = state
        publishConnections()
        return Lease(this, modpackId, state)
    }

    override fun <P, R> register(
        command: GameBridgeCommand<P, R>,
        handler: suspend (P) -> R,
    ) {
        handlers[command.commandName] = { payload ->
            val decoded = GameBridgeJson.decodeFromJsonElement(command.payloadSerializer, payload)
            val result = handler(decoded)
            GameBridgeJson.encodeToJsonElement(command.resultSerializer, result)
        }
    }

    override suspend fun <P, R> request(
        modpackId: UUID,
        command: GameBridgeCommand<P, R>,
        payload: P,
    ): GameBridgeResult<R> {
        val connection = leases[modpackId.toString()]?.connection?.get()
            ?: return GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED, "Game is not connected")
        return connection.request(command, payload)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        leases.values.forEach { lease ->
            lease.connection.getAndSet(null)?.closeLater()
        }
        leases.clear()
        engineRef.getAndSet(null)?.stop(1000, 2000)
        scope.cancel()
        mutableConnectedModpacks.value = emptySet()
        logger.info { "Game Bridge host stopped" }
    }

    private fun tryStart(port: Int): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? {
        val engine = embeddedServer(CIO, host = host, port = port) {
            install(WebSockets) {
                pingPeriodMillis = 5_000L
                timeoutMillis = 10_000L
            }
            routing {
                post("/app/activate") {
                    if (call.request.headers[HttpHeaders.Origin] != null) {
                        call.respond(HttpStatusCode.Forbidden)
                        return@post
                    }
                    call.respond(
                        if (windowController.show()) HttpStatusCode.NoContent
                        else HttpStatusCode.ServiceUnavailable,
                    )
                }
                webSocket("/game/{modpackId}") {
                    if (call.request.headers[HttpHeaders.Origin] != null) {
                        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Browser origins are not allowed"))
                        return@webSocket
                    }
                    val modpackId = call.parameters["modpackId"] ?: run {
                        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Missing modpack id"))
                        return@webSocket
                    }
                    val lease = leases[modpackId] ?: run {
                        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Game Bridge is not allowed"))
                        return@webSocket
                    }
                    val connection = GameBridgeServerConnection(
                        session = this,
                        handlers = handlers,
                        scope = scope,
                        logger = logger,
                    )
                    lease.connection.getAndSet(connection)?.let { previous ->
                        logger.info { "Replacing Game Bridge connection for modpack $modpackId" }
                        previous.closeLater()
                    }
                    publishConnections()
                    logger.info { "Game Bridge connected for modpack $modpackId" }
                    try {
                        connection.receiveLoop()
                    } finally {
                        if (lease.connection.compareAndSet(connection, null)) {
                            publishConnections()
                        }
                        connection.closeLater()
                        logger.info { "Game Bridge disconnected for modpack $modpackId" }
                    }
                }
            }
        }
        return try {
            engine.start(wait = false)
            engine
        } catch (error: Throwable) {
            engine.stop(1000, 2000)
            if (port == preferredPort && error.isAddressInUse()) return null
            throw error
        }
    }

    private fun publishConnections() {
        mutableConnectedModpacks.value = leases.values
            .filter { it.connection.get() != null }
            .mapTo(linkedSetOf()) { it.modpackId }
    }

    private fun Throwable.isAddressInUse(): Boolean =
        generateSequence(this) { it.cause }.any {
            it is BindException || it.message?.contains("Address already in use", ignoreCase = true) == true
        }

    private class Lease(
        private val host: DefaultGameBridgeHost,
        override val modpackId: UUID,
        private val state: LeaseState,
    ) : GameBridgeLease {
        private val closed = AtomicBoolean(false)

        override fun close() {
            if (closed.compareAndSet(false, true)) host.revoke(modpackId, state)
        }
    }

    private fun revoke(modpackId: UUID, state: LeaseState) {
        if (leases.remove(modpackId.toString(), state)) {
            state.connection.getAndSet(null)?.closeLater()
        }
        publishConnections()
    }

    private class LeaseState(val modpackId: UUID) {
        val connection = AtomicReference<GameBridgeServerConnection?>()
    }

    private companion object {
        const val DEFAULT_PORT = 56565
    }
}

private class GameBridgeServerConnection(
    private val session: DefaultWebSocketServerSession,
    private val handlers: Map<String, suspend (JsonElement) -> JsonElement>,
    private val scope: CoroutineScope,
    private val logger: io.github.oshai.kotlinlogging.KLogger,
) {
    private val pending = ConcurrentHashMap<String, PendingRequest>()
    private val outboundSlots = Semaphore(64)
    private val inboundSlots = Semaphore(64)
    private val sendMutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val handlerJobs = ConcurrentHashMap.newKeySet<Job>()

    suspend fun receiveLoop() {
        try {
            for (frame in session.incoming) {
                if (frame !is Frame.Text) {
                    close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "Text frames are required"))
                    return
                }
                val envelope = try {
                    GameBridgeCodec.decodeEnvelope(frame.readText())
                } catch (error: Throwable) {
                    logger.warn(error) { "Invalid Game Bridge JSON" }
                    close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "Invalid Game Bridge message"))
                    return
                }
                when (envelope.type) {
                    GameBridgeMessageType.REQUEST -> receiveRequest(envelope)
                    GameBridgeMessageType.RESPONSE -> receiveResponse(envelope)
                }
            }
        } finally {
            closePending()
        }
    }

    suspend fun <P, R> request(
        command: GameBridgeCommand<P, R>,
        payload: P,
    ): GameBridgeResult<R> {
        if (closed.get()) return GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED, "Connection closed")
        if (!outboundSlots.tryAcquire()) {
            return GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED, "Too many pending requests")
        }
        val id = newGameBridgeRequestId()
        val deferred = CompletableDeferred<GameBridgeResult<Any?>>()
        val pendingRequest = PendingRequest(
            deferred = deferred,
            decode = { envelope ->
                @Suppress("UNCHECKED_CAST")
                GameBridgeCodec.decodeResult(command, envelope) as GameBridgeResult<Any?>
            },
        )
        pending[id] = pendingRequest
        try {
            send(GameBridgeCodec.encodeRequest(id, command, payload))
            logger.debug { "Game Bridge request id=$id command=${command.commandName}" }
            val result = withTimeoutOrNull(5.seconds) { deferred.await() }
                ?: GameBridgeResult.Failed(GameBridgeStatus.TIMEOUT)
            pending.remove(id, pendingRequest)
            @Suppress("UNCHECKED_CAST")
            return result as GameBridgeResult<R>
        } catch (error: kotlinx.coroutines.CancellationException) {
            pending.remove(id, pendingRequest)
            throw error
        } catch (error: Throwable) {
            pending.remove(id, pendingRequest)
            logger.warn(error) { "Game Bridge request failed" }
            return GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED)
        } finally {
            outboundSlots.release()
        }
    }

    fun closeLater() {
        closePending()
        scope.launch { close(CloseReason(CloseReason.Codes.NORMAL, "Connection closed")) }
    }

    private suspend fun receiveRequest(envelope: calebxzau.craftrdi.shared.gamebridge.GameBridgeWireEnvelope) {
        if (!inboundSlots.tryAcquire()) {
            send(GameBridgeCodec.encodeFailure(envelope.id, GameBridgeStatus.COMMAND_FAILED, "Too many in-flight requests"))
            return
        }
        val job = scope.launch {
            try {
                val command = envelope.command!!
                val handler = handlers[command]
                if (handler == null) {
                    logger.warn { "Unknown Game Bridge command=$command" }
                    send(GameBridgeCodec.encodeFailure(envelope.id, GameBridgeStatus.UNKNOWN_COMMAND))
                    return@launch
                }
                val result = try {
                    withTimeout(4.seconds) { handler(envelope.payload!!) }
                } catch (error: SerializationException) {
                    logger.warn(error) { "Invalid Game Bridge payload command=$command" }
                    send(GameBridgeCodec.encodeFailure(envelope.id, GameBridgeStatus.INVALID_PAYLOAD))
                    return@launch
                } catch (error: TimeoutCancellationException) {
                    logger.warn { "Game Bridge handler timed out command=$command" }
                    send(GameBridgeCodec.encodeFailure(envelope.id, GameBridgeStatus.TIMEOUT))
                    return@launch
                } catch (error: GameBridgeCommandFailure) {
                    logger.error(error) { "Game Bridge handler failed command=$command" }
                    send(GameBridgeCodec.encodeFailure(envelope.id, GameBridgeStatus.COMMAND_FAILED, error.message))
                    return@launch
                } catch (error: Throwable) {
                    logger.error(error) { "Game Bridge handler failed command=$command" }
                    send(GameBridgeCodec.encodeFailure(envelope.id, GameBridgeStatus.COMMAND_FAILED, SAFE_FAILURE_MESSAGE))
                    return@launch
                }
                send(
                    GameBridgeCodec.encodeSuccessElement(
                        id = envelope.id,
                        result = result,
                    ),
                )
            } finally {
                inboundSlots.release()
            }
        }
        handlerJobs += job
        job.invokeOnCompletion { handlerJobs -= job }
    }

    private suspend fun receiveResponse(envelope: calebxzau.craftrdi.shared.gamebridge.GameBridgeWireEnvelope) {
        val request = pending[envelope.id]
        if (request == null) {
            logger.debug { "Ignoring unknown late Game Bridge response id=${envelope.id}" }
            return
        }
        val result = runCatching { request.decode(envelope) }
            .getOrElse {
                logger.warn(it) { "Invalid Game Bridge response id=${envelope.id}" }
                GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED)
            }
        request.deferred.complete(result)
    }

    private suspend fun send(text: String) {
        if (closed.get()) return
        sendMutex.withLock { session.send(Frame.Text(text)) }
    }

    private suspend fun close(reason: CloseReason) {
        if (!closed.compareAndSet(false, true)) return
        closePending()
        handlerJobs.forEach { it.cancel() }
        try {
            session.close(reason)
        } catch (_: Exception) {
            logger.debug { "Game Bridge connection was already closed" }
        }
    }

    private fun closePending() {
        val failure = GameBridgeResult.Failed(GameBridgeStatus.COMMAND_FAILED, "Connection closed")
        pending.values.forEach { it.deferred.complete(failure) }
        pending.clear()
    }

    private data class PendingRequest(
        val deferred: CompletableDeferred<GameBridgeResult<Any?>>,
        val decode: (calebxzau.craftrdi.shared.gamebridge.GameBridgeWireEnvelope) -> GameBridgeResult<Any?>,
    )

    private companion object {
        const val SAFE_FAILURE_MESSAGE = "Command failed"
    }
}

class DesktopWindowController(
    private val title: String = "craftrdi",
    private val dispatcher: CoroutineDispatcher = Dispatchers.Swing,
) : WindowController {
    private val registeredWindow = AtomicReference<Window?>()

    fun register(window: Window) {
        registeredWindow.set(window)
    }

    fun registerCurrentWindow() {
        Window.getWindows().lastOrNull { candidate ->
            candidate.isDisplayable && (candidate as? AwtFrame)?.title == title
        }?.let(registeredWindow::set)
    }

    override suspend fun show(): Boolean {
        val window = withContext(dispatcher) {
            val target = registeredWindow.get()
                ?: Window.getWindows().lastOrNull { candidate ->
                    candidate.isDisplayable && (candidate as? AwtFrame)?.title == title
                }
            target?.apply {
                if (!isVisible) isVisible = true
                if (this is AwtFrame) extendedState = extendedState and AwtFrame.ICONIFIED.inv()
                toFront()
                requestFocus()
            }
        } ?: return false
        repeat(25) {
            if (window.isFocused) return true
            delay(20)
        }
        return window.isFocused
    }
}
