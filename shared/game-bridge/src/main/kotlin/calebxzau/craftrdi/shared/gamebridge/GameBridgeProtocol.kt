package calebxzau.craftrdi.shared.gamebridge

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

val GameBridgeJson = Json {
    encodeDefaults = true
    explicitNulls = true
    ignoreUnknownKeys = false
    isLenient = false
}

@Serializable
enum class GameBridgeMessageType {
    REQUEST,
    RESPONSE,
}

@Serializable
enum class GameBridgeStatus {
    OK,
    TIMEOUT,
    UNKNOWN_COMMAND,
    INVALID_PAYLOAD,
    COMMAND_FAILED,
}

@Serializable
data class GameBridgeWireEnvelope(
    val type: GameBridgeMessageType,
    val id: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val command: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val payload: JsonElement? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val status: GameBridgeStatus? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val result: JsonElement? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val message: String? = null,
)

abstract class GameBridgeCommand<P, R>(
    val payloadSerializer: KSerializer<P>,
    val resultSerializer: KSerializer<R>,
) {
    val commandName: String
        get() = this::class.simpleName ?: error("Anonymous Game Bridge command")
}

sealed interface GameBridgeResult<out R> {
    data class Ok<R>(val value: R) : GameBridgeResult<R>

    data class Failed(
        val status: GameBridgeStatus,
        val message: String? = null,
    ) : GameBridgeResult<Nothing> {
        init {
            require(status != GameBridgeStatus.OK) { "A failed result cannot have status OK" }
        }
    }
}

class GameBridgeCommandFailure(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

@Serializable
data class ScreenGetResult(
    val className: String?,
)

object ScreenGet : GameBridgeCommand<Unit, ScreenGetResult>(
    payloadSerializer = Unit.serializer(),
    resultSerializer = ScreenGetResult.serializer(),
)

object WindowShow : GameBridgeCommand<Unit, Unit>(
    payloadSerializer = Unit.serializer(),
    resultSerializer = Unit.serializer(),
)

object GameBridgeCommands {
    val all: List<GameBridgeCommand<*, *>> = listOf(ScreenGet, WindowShow)

    private val byName = all.associateBy { it.commandName }

    fun find(name: String): GameBridgeCommand<*, *>? = byName[name]
}

object GameBridgeCodec {
    fun decodeEnvelope(text: String): GameBridgeWireEnvelope {
        val root = GameBridgeJson.parseToJsonElement(text).jsonObject
        val envelope = GameBridgeJson.decodeFromJsonElement(
            GameBridgeWireEnvelope.serializer(),
            root,
        )
        require(envelope.id.isNotEmpty()) { "Game Bridge message id is empty" }
        when (envelope.type) {
            GameBridgeMessageType.REQUEST -> {
                require("status" !in root && "result" !in root && "message" !in root) {
                    "Request response-only fields are not allowed"
                }
                require(envelope.command != null) { "Request command is missing" }
                require(envelope.payload != null) { "Request payload is missing" }
                require(envelope.status == null) { "Request status is not allowed" }
                require(envelope.result == null) { "Request result is not allowed" }
                require(envelope.message == null) { "Request message is not allowed" }
            }

            GameBridgeMessageType.RESPONSE -> {
                require("command" !in root && "payload" !in root) {
                    "Response request-only fields are not allowed"
                }
                require(envelope.status != null) { "Response status is missing" }
                require(envelope.command == null) { "Response command is not allowed" }
                require(envelope.payload == null) { "Response payload is not allowed" }
                if (envelope.status == GameBridgeStatus.OK) {
                    require("result" in root) { "Successful response result is missing" }
                    require(envelope.result != null) { "Successful response result is missing" }
                    require("message" !in root) { "Successful response message is not allowed" }
                    require(envelope.message == null) { "Successful response message is not allowed" }
                } else {
                    require("result" !in root) { "Failed response result is not allowed" }
                    require(envelope.result == null) { "Failed response result is not allowed" }
                }
            }
        }
        return envelope
    }

    fun <P> encodeRequest(id: String, command: GameBridgeCommand<P, *>, payload: P): String {
        val payloadElement = GameBridgeJson.encodeToJsonElement(command.payloadSerializer, payload)
        return encodeEnvelope(
            GameBridgeWireEnvelope(
                type = GameBridgeMessageType.REQUEST,
                id = id,
                command = command.commandName,
                payload = payloadElement,
            ),
        )
    }

    fun <R> encodeSuccess(id: String, command: GameBridgeCommand<*, R>, result: R): String {
        val resultElement = GameBridgeJson.encodeToJsonElement(command.resultSerializer, result)
        return encodeEnvelope(
            GameBridgeWireEnvelope(
                type = GameBridgeMessageType.RESPONSE,
                id = id,
                status = GameBridgeStatus.OK,
                result = resultElement,
            ),
        )
    }

    fun encodeFailure(id: String, status: GameBridgeStatus, message: String? = null): String {
        require(status != GameBridgeStatus.OK) { "A failed response cannot have status OK" }
        return encodeEnvelope(
            GameBridgeWireEnvelope(
                type = GameBridgeMessageType.RESPONSE,
                id = id,
                status = status,
                message = message,
            ),
        )
    }

    fun encodeSuccessElement(id: String, result: JsonElement): String =
        encodeEnvelope(
            GameBridgeWireEnvelope(
                type = GameBridgeMessageType.RESPONSE,
                id = id,
                status = GameBridgeStatus.OK,
                result = result,
            ),
        )

    fun <P> decodePayload(
        command: GameBridgeCommand<P, *>,
        envelope: GameBridgeWireEnvelope,
    ): P {
        require(envelope.type == GameBridgeMessageType.REQUEST)
        require(envelope.command == command.commandName)
        return GameBridgeJson.decodeFromJsonElement(command.payloadSerializer, envelope.payload!!)
    }

    fun <R> decodeResult(
        command: GameBridgeCommand<*, R>,
        envelope: GameBridgeWireEnvelope,
    ): GameBridgeResult<R> {
        require(envelope.type == GameBridgeMessageType.RESPONSE)
        val status = envelope.status ?: error("Response status is missing")
        if (status != GameBridgeStatus.OK) {
            return GameBridgeResult.Failed(status, envelope.message)
        }
        return GameBridgeResult.Ok(
            GameBridgeJson.decodeFromJsonElement(command.resultSerializer, envelope.result!!),
        )
    }

    private fun encodeEnvelope(envelope: GameBridgeWireEnvelope): String =
        GameBridgeJson.encodeToString(
            JsonObject.serializer(),
            buildJsonObject {
                put("type", GameBridgeJson.encodeToJsonElement(envelope.type))
                put("id", JsonPrimitive(envelope.id))
                envelope.command?.let { put("command", JsonPrimitive(it)) }
                envelope.payload?.let { put("payload", it) }
                envelope.status?.let { put("status", GameBridgeJson.encodeToJsonElement(it)) }
                envelope.result?.let { put("result", it) }
                envelope.message?.let { put("message", JsonPrimitive(it)) }
            },
        )
}

@OptIn(ExperimentalUuidApi::class)
fun newGameBridgeRequestId(): String = Uuid.generateV7().toString()
