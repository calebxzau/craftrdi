package calebxzau.craftrdi.client.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.toPixelMap
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.joml.Matrix4f
import org.joml.Vector3f
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.lwjgl.BufferUtils
import org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MAJOR
import org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MINOR
import org.lwjgl.glfw.GLFW.GLFW_FALSE
import org.lwjgl.glfw.GLFW.GLFW_OPENGL_CORE_PROFILE
import org.lwjgl.glfw.GLFW.GLFW_OPENGL_PROFILE
import org.lwjgl.glfw.GLFW.GLFW_VISIBLE
import org.lwjgl.glfw.GLFW.glfwCreateWindow
import org.lwjgl.glfw.GLFW.glfwDefaultWindowHints
import org.lwjgl.glfw.GLFW.glfwDestroyWindow
import org.lwjgl.glfw.GLFW.glfwInit
import org.lwjgl.glfw.GLFW.glfwMakeContextCurrent
import org.lwjgl.glfw.GLFW.glfwTerminate
import org.lwjgl.glfw.GLFW.glfwWindowHint
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.GL_BLEND
import org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_TEST
import org.lwjgl.opengl.GL11.GL_FLOAT
import org.lwjgl.opengl.GL11.GL_LINEAR
import org.lwjgl.opengl.GL11.GL_LEQUAL
import org.lwjgl.opengl.GL11.GL_NEAREST
import org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA
import org.lwjgl.opengl.GL11.GL_RGBA
import org.lwjgl.opengl.GL11.GL_RGBA8
import org.lwjgl.opengl.GL11.GL_SRC_ALPHA
import org.lwjgl.opengl.GL11.GL_TEXTURE_2D
import org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER
import org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER
import org.lwjgl.opengl.GL11.GL_TRIANGLES
import org.lwjgl.opengl.GL11.GL_UNPACK_ALIGNMENT
import org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL11.glBindTexture
import org.lwjgl.opengl.GL11.glBlendFunc
import org.lwjgl.opengl.GL11.glClear
import org.lwjgl.opengl.GL11.glClearColor
import org.lwjgl.opengl.GL11.glDeleteTextures
import org.lwjgl.opengl.GL11.glDepthFunc
import org.lwjgl.opengl.GL11.glDrawArrays
import org.lwjgl.opengl.GL11.glEnable
import org.lwjgl.opengl.GL11.glGenTextures
import org.lwjgl.opengl.GL11.glPixelStorei
import org.lwjgl.opengl.GL11.glReadPixels
import org.lwjgl.opengl.GL11.glTexImage2D
import org.lwjgl.opengl.GL11.glTexParameteri
import org.lwjgl.opengl.GL11.glViewport
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL12.GL_BGRA
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL13.glActiveTexture
import org.lwjgl.opengl.GL14.GL_DEPTH_COMPONENT24
import org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER
import org.lwjgl.opengl.GL15.GL_READ_ONLY
import org.lwjgl.opengl.GL15.GL_STATIC_DRAW
import org.lwjgl.opengl.GL15.GL_STREAM_READ
import org.lwjgl.opengl.GL15.glBindBuffer
import org.lwjgl.opengl.GL15.glBufferData
import org.lwjgl.opengl.GL15.glDeleteBuffers
import org.lwjgl.opengl.GL15.glGenBuffers
import org.lwjgl.opengl.GL15.glMapBuffer
import org.lwjgl.opengl.GL15.glUnmapBuffer
import org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER
import org.lwjgl.opengl.GL20.GL_COMPILE_STATUS
import org.lwjgl.opengl.GL20.GL_FRAGMENT_SHADER
import org.lwjgl.opengl.GL20.GL_LINK_STATUS
import org.lwjgl.opengl.GL20.GL_VERTEX_SHADER
import org.lwjgl.opengl.GL20.glAttachShader
import org.lwjgl.opengl.GL20.glCompileShader
import org.lwjgl.opengl.GL20.glCreateProgram
import org.lwjgl.opengl.GL20.glCreateShader
import org.lwjgl.opengl.GL20.glDeleteProgram
import org.lwjgl.opengl.GL20.glDeleteShader
import org.lwjgl.opengl.GL20.glEnableVertexAttribArray
import org.lwjgl.opengl.GL20.glGetProgramInfoLog
import org.lwjgl.opengl.GL20.glGetProgrami
import org.lwjgl.opengl.GL20.glGetShaderInfoLog
import org.lwjgl.opengl.GL20.glGetShaderi
import org.lwjgl.opengl.GL20.glGetUniformLocation
import org.lwjgl.opengl.GL20.glLinkProgram
import org.lwjgl.opengl.GL20.glShaderSource
import org.lwjgl.opengl.GL20.glUniform1i
import org.lwjgl.opengl.GL20.glUniformMatrix4fv
import org.lwjgl.opengl.GL20.glUseProgram
import org.lwjgl.opengl.GL20.glVertexAttribPointer
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL30.glBindFramebuffer
import org.lwjgl.opengl.GL30.glBindRenderbuffer
import org.lwjgl.opengl.GL30.glBlitFramebuffer
import org.lwjgl.opengl.GL30.glCheckFramebufferStatus
import org.lwjgl.opengl.GL30.glDeleteFramebuffers
import org.lwjgl.opengl.GL30.glDeleteRenderbuffers
import org.lwjgl.opengl.GL30.glDeleteVertexArrays
import org.lwjgl.opengl.GL30.glFramebufferRenderbuffer
import org.lwjgl.opengl.GL30.glFramebufferTexture2D
import org.lwjgl.opengl.GL30.glGenFramebuffers
import org.lwjgl.opengl.GL30.glGenRenderbuffers
import org.lwjgl.opengl.GL30.glGenVertexArrays
import org.lwjgl.opengl.GL30.glRenderbufferStorageMultisample
import org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0
import org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_DEPTH_ATTACHMENT
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_COMPLETE
import org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER
import org.lwjgl.opengl.GL30.GL_RENDERBUFFER
import org.lwjgl.system.MemoryUtil.NULL
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun GpuPlayerModel(
    skin: ImageBitmap?,
    slim: Boolean,
    modifier: Modifier = Modifier,
    backgroundColor: Color
) {
    val pixels = remember(skin, slim) {
        skin?.let { PlayerSkinPixels.from(it, slim) }
    }
    val controller = remember { SharedPlayerModelRenderer.register() }
    val frame by controller.frame.collectAsState()
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(controller, pixels, backgroundColor, viewportSize) {
        controller.update(
            skin = pixels,
            background = RenderColor(backgroundColor.red, backgroundColor.green, backgroundColor.blue)
        )
        controller.resize(viewportSize.width, viewportSize.height)
    }
    DisposableEffect(controller) {
        onDispose(controller::close)
    }

    Box(
        modifier = modifier
            .background(backgroundColor)
            .onSizeChanged { viewportSize = it }
            .pointerInput(controller) {
                detectDragGestures(
                    onDragStart = { controller.startDragging() },
                    onDragEnd = { controller.stopDragging() },
                    onDragCancel = { controller.stopDragging() }
                ) { change, dragAmount ->
                    change.consume()
                    controller.drag(dragAmount)
                }
            }
    ) {
        frame?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds
            )
        }
    }
}

private data class RenderColor(
    val red: Float,
    val green: Float,
    val blue: Float
)

private data class RenderRequest(
    val width: Int = 0,
    val height: Int = 0,
    val skin: PlayerSkinPixels? = null,
    val background: RenderColor = RenderColor(0f, 0f, 0f)
)

private class PlayerModelRenderController(
    private val model: PlayerModelState
) : AutoCloseable {
    private val renderer = SharedPlayerModelRenderer
    val frame = model.frame

    fun update(skin: PlayerSkinPixels?, background: RenderColor) {
        model.request.updateAndGet { it.copy(skin = skin, background = background) }
        renderer.requestFrame()
    }

    fun resize(width: Int, height: Int) {
        model.request.updateAndGet { it.copy(width = width, height = height) }
        renderer.requestFrame()
    }

    fun startDragging() {
        synchronized(model.viewLock) {
            model.dragging = true
        }
    }

    fun stopDragging() {
        synchronized(model.viewLock) {
            model.dragging = false
        }
    }

    fun drag(delta: Offset) {
        synchronized(model.viewLock) {
            model.yawDeg += delta.x * 0.65f
            model.pitchDeg = (model.pitchDeg - delta.y * 0.4f).coerceIn(-60f, 60f)
        }
    }

    override fun close() {
        renderer.unregister(model)
    }
}

private class PlayerModelState(
    val id: Long
) {
    @Volatile
    var active = true
    val request = AtomicReference(RenderRequest())
    private val _frame = MutableStateFlow<ImageBitmap?>(null)
    val frame = _frame.asStateFlow()
    val viewLock = Any()
    var yawDeg = 0f
    var pitchDeg = 0f
    var dragging = false
    val animationStartNanos = System.nanoTime()
    val gpu = PlayerModelGpuState()
    val readback = PboReadback()
    val bitmapBuffer = FrameBitmapBuffer()

    fun publish(frame: ImageBitmap) {
        _frame.value = frame
    }
}

private object SharedPlayerModelRenderer : AutoCloseable {
    private val logger = KotlinLogging.logger {}
    private val nextId = AtomicLong()
    private val models = ConcurrentHashMap<Long, PlayerModelState>()
    private val retiredModels = ConcurrentLinkedQueue<PlayerModelState>()
    private val threadLock = Any()
    @Volatile
    private var running = true
    @Volatile
    private var renderThread: Thread? = null

    init {
        ensureRenderThread()
        Runtime.getRuntime().addShutdownHook(
            Thread(::close, "craftrdi-player-model-shutdown")
        )
    }

    fun register(): PlayerModelRenderController {
        val model = PlayerModelState(nextId.incrementAndGet())
        models[model.id] = model
        wakeRenderer()
        return PlayerModelRenderController(model)
    }

    fun unregister(model: PlayerModelState) {
        model.active = false
        if (models.remove(model.id, model)) {
            retiredModels += model
        }
        wakeRenderer()
    }

    fun requestFrame() {
        wakeRenderer()
    }

    private fun wakeRenderer() {
        ensureRenderThread()
        renderThread?.let(LockSupport::unpark)
    }

    private fun ensureRenderThread() {
        if (!running || renderThread?.isAlive == true) return
        synchronized(threadLock) {
            if (!running || renderThread?.isAlive == true) return
            renderThread = Thread(::renderLoop, "craftrdi-player-model-renderer").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun renderLoop() {
        var window = NULL
        try {
            check(glfwInit()) { "Failed to initialize GLFW" }
            glfwDefaultWindowHints()
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 5)
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE)
            window = glfwCreateWindow(1, 1, "craftrdi-player-model", NULL, NULL)
            check(window != NULL) { "Failed to create the player-model OpenGL context" }
            glfwMakeContextCurrent(window)
            GL.createCapabilities()

            val renderer = PlayerModelGlRenderer()
            val framebuffers = MsaaFramebufferPool()
            try {
                renderer.initialize()
                var lastFrameNanos = 0L
                var nextFrameNanos = System.nanoTime()

                while (running) {
                    releaseRetiredModels(renderer)
                    if (models.isEmpty()) {
                        LockSupport.park()
                        nextFrameNanos = System.nanoTime()
                        lastFrameNanos = 0L
                        continue
                    }

                    val now = System.nanoTime()
                    val waitNanos = nextFrameNanos - now
                    if (waitNanos > 0L) {
                        LockSupport.parkNanos(waitNanos)
                        continue
                    }

                    val deltaSeconds = if (lastFrameNanos == 0L) {
                        0f
                    } else {
                        ((now - lastFrameNanos) / 1_000_000_000f).coerceAtMost(0.1f)
                    }
                    lastFrameNanos = now
                    models.values.forEach { model ->
                        renderModel(renderer, framebuffers, model, now, deltaSeconds)
                    }
                    nextFrameNanos += FRAME_INTERVAL_NANOS
                    if (nextFrameNanos <= now) {
                        nextFrameNanos = now + FRAME_INTERVAL_NANOS
                    }
                }
            } finally {
                models.values.forEach { releaseModel(renderer, it) }
                while (true) {
                    val model = retiredModels.poll() ?: break
                    releaseModel(renderer, model)
                }
                framebuffers.close()
                renderer.close()
            }
        } catch (exception: Exception) {
            logger.error(exception) { "Failed to render GPU player model" }
        } finally {
            GL.setCapabilities(null)
            if (window != NULL) {
                glfwMakeContextCurrent(NULL)
                glfwDestroyWindow(window)
            }
            glfwTerminate()
            synchronized(threadLock) {
                if (renderThread === Thread.currentThread()) {
                    renderThread = null
                }
            }
        }
    }

    private fun renderModel(
        renderer: PlayerModelGlRenderer,
        framebuffers: MsaaFramebufferPool,
        model: PlayerModelState,
        now: Long,
        deltaSeconds: Float
    ) {
        if (!model.active) return
        val request = model.request.get()
        if (request.width <= 0 || request.height <= 0) return
        val size = constrainedRenderSize(request.width, request.height)
        val framebuffer = framebuffers.get(size)
        renderer.updateSkin(model.gpu, request.skin)
        val (yaw, pitch) = synchronized(model.viewLock) {
            if (!model.dragging) model.yawDeg += ROTATION_SPEED_DEG_PER_SECOND * deltaSeconds
            model.yawDeg to model.pitchDeg
        }
        val timeSeconds = (now - model.animationStartNanos) / 1_000_000_000f
        val walkPhase = Math.toDegrees((timeSeconds * 5f).toDouble()).toFloat() % 360f

        framebuffer.bindForRender()
        renderer.render(
            model = model.gpu,
            width = size.width,
            height = size.height,
            yawDeg = yaw,
            pitchDeg = pitch,
            walkPhaseDeg = walkPhase,
            clearColor = request.background
        )
        framebuffer.resolveForRead()
        model.readback.capture(size.width, size.height) { pixels ->
            model.publish(model.bitmapBuffer.update(pixels, size.width, size.height))
        }
    }

    private fun releaseRetiredModels(renderer: PlayerModelGlRenderer) {
        while (true) {
            val model = retiredModels.poll() ?: return
            releaseModel(renderer, model)
        }
    }

    private fun releaseModel(renderer: PlayerModelGlRenderer, model: PlayerModelState) {
        model.readback.close()
        model.bitmapBuffer.close()
        renderer.release(model.gpu)
    }

    override fun close() {
        if (!running) return
        running = false
        renderThread?.let {
            LockSupport.unpark(it)
            it.join()
        }
    }
}

private data class RenderSize(val width: Int, val height: Int)

private fun constrainedRenderSize(width: Int, height: Int): RenderSize {
    val longestSide = max(width, height)
    if (longestSide <= MAX_RENDER_SIDE) return RenderSize(width, height)
    val scale = MAX_RENDER_SIDE.toFloat() / longestSide
    return RenderSize(
        width = (width * scale).roundToInt().coerceAtLeast(1),
        height = (height * scale).roundToInt().coerceAtLeast(1)
    )
}

private class MsaaFramebufferPool : AutoCloseable {
    private val framebuffers = LinkedHashMap<RenderSize, OffscreenMsaaFramebuffer>(
        MAX_FRAMEBUFFER_CACHE_SIZE,
        0.75f,
        true
    )

    fun get(size: RenderSize): OffscreenMsaaFramebuffer {
        framebuffers[size]?.let { return it }
        if (framebuffers.size >= MAX_FRAMEBUFFER_CACHE_SIZE) {
            val eldest = framebuffers.entries.iterator()
            if (eldest.hasNext()) {
                eldest.next().also {
                    it.value.close()
                    eldest.remove()
                }
            }
        }
        return OffscreenMsaaFramebuffer(size.width, size.height).also {
            framebuffers[size] = it
        }
    }

    override fun close() {
        framebuffers.values.forEach(OffscreenMsaaFramebuffer::close)
        framebuffers.clear()
    }
}

private class OffscreenMsaaFramebuffer(
    private val width: Int,
    private val height: Int
) : AutoCloseable {
    private val multisampleFramebuffer = glGenFramebuffers()
    private val multisampleColor = glGenRenderbuffers()
    private val multisampleDepth = glGenRenderbuffers()
    private val resolveFramebuffer = glGenFramebuffers()
    private val resolveTexture = glGenTextures()

    init {
        glBindFramebuffer(GL_FRAMEBUFFER, multisampleFramebuffer)
        glBindRenderbuffer(GL_RENDERBUFFER, multisampleColor)
        glRenderbufferStorageMultisample(GL_RENDERBUFFER, MSAA_SAMPLES, GL_RGBA8, width, height)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, multisampleColor)
        glBindRenderbuffer(GL_RENDERBUFFER, multisampleDepth)
        glRenderbufferStorageMultisample(GL_RENDERBUFFER, MSAA_SAMPLES, GL_DEPTH_COMPONENT24, width, height)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, multisampleDepth)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
            "Player-model MSAA framebuffer is incomplete"
        }

        glBindFramebuffer(GL_FRAMEBUFFER, resolveFramebuffer)
        glBindTexture(GL_TEXTURE_2D, resolveTexture)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, resolveTexture, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
            "Player-model resolve framebuffer is incomplete"
        }
    }

    fun bindForRender() {
        glBindFramebuffer(GL_FRAMEBUFFER, multisampleFramebuffer)
    }

    fun resolveForRead() {
        glBindFramebuffer(GL_READ_FRAMEBUFFER, multisampleFramebuffer)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, resolveFramebuffer)
        glBlitFramebuffer(
            0, 0, width, height,
            0, 0, width, height,
            GL_COLOR_BUFFER_BIT,
            GL_NEAREST
        )
        glBindFramebuffer(GL_READ_FRAMEBUFFER, resolveFramebuffer)
    }

    override fun close() {
        glDeleteTextures(resolveTexture)
        glDeleteRenderbuffers(multisampleDepth)
        glDeleteRenderbuffers(multisampleColor)
        glDeleteFramebuffers(resolveFramebuffer)
        glDeleteFramebuffers(multisampleFramebuffer)
    }
}

private class PboReadback : AutoCloseable {
    private val buffers = IntArray(2)
    private var byteSize = 0
    private var writeIndex = 0
    private var queuedFrames = 0

    fun capture(width: Int, height: Int, consume: (ByteBuffer) -> Unit) {
        ensureCapacity(width * height * 4)
        glBindBuffer(GL_PIXEL_PACK_BUFFER, buffers[writeIndex])
        glReadPixels(0, 0, width, height, GL_BGRA, GL_UNSIGNED_BYTE, 0L)

        if (queuedFrames > 0) {
            val readIndex = (writeIndex + 1) % buffers.size
            glBindBuffer(GL_PIXEL_PACK_BUFFER, buffers[readIndex])
            val mapped = glMapBuffer(GL_PIXEL_PACK_BUFFER, GL_READ_ONLY, byteSize.toLong(), null)
            mapped?.let {
                try {
                    consume(it)
                } finally {
                    glUnmapBuffer(GL_PIXEL_PACK_BUFFER)
                }
            }
        } else {
            queuedFrames++
        }
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
        writeIndex = (writeIndex + 1) % buffers.size
    }

    private fun ensureCapacity(requiredBytes: Int) {
        if (byteSize == requiredBytes) return
        close()
        byteSize = requiredBytes
        repeat(buffers.size) { index ->
            buffers[index] = glGenBuffers()
            glBindBuffer(GL_PIXEL_PACK_BUFFER, buffers[index])
            glBufferData(GL_PIXEL_PACK_BUFFER, byteSize.toLong(), GL_STREAM_READ)
        }
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
        writeIndex = 0
        queuedFrames = 0
    }

    override fun close() {
        buffers.forEach { if (it != 0) glDeleteBuffers(it) }
        buffers.fill(0)
        byteSize = 0
        writeIndex = 0
        queuedFrames = 0
    }
}

private class FrameBitmapBuffer : AutoCloseable {
    private var width = 0
    private var height = 0
    private var pixels = ByteArray(0)
    private var imageInfo = ImageInfo.makeS32(1, 1, ColorAlphaType.OPAQUE)

    fun update(source: ByteBuffer, width: Int, height: Int): ImageBitmap {
        ensureSize(width, height)
        val rowBytes = width * 4
        repeat(height) { targetY ->
            source.position((height - targetY - 1) * rowBytes)
            source.get(pixels, targetY * rowBytes, rowBytes)
        }
        return Image.makeRaster(imageInfo, pixels, rowBytes).toComposeImageBitmap()
    }

    private fun ensureSize(width: Int, height: Int) {
        if (this.width == width && this.height == height) return
        this.width = width
        this.height = height
        pixels = ByteArray(width * height * 4)
        imageInfo = ImageInfo.makeS32(width, height, ColorAlphaType.OPAQUE)
    }

    override fun close() {
        pixels = ByteArray(0)
        width = 0
        height = 0
    }
}

private class PlayerModelGpuState {
    var skin: PlayerSkinPixels? = null
    var texture = 0
    var meshKey: PlayerMeshKey? = null
}

private data class PlayerMeshKey(
    val slim: Boolean,
    val legacy: Boolean
)

private data class GpuPlayerMesh(
    val vertexArray: Int,
    val vertexBuffer: Int,
    val vertexCount: Int,
    val armPivotX: Float
)

private class PlayerModelGlRenderer : AutoCloseable {
    private var program = 0
    private var projectionLocation = -1
    private var viewLocation = -1
    private var skinLocation = -1
    private val boneLocations = IntArray(ModelPart.entries.size)
    private val matrixBuffer = BufferUtils.createFloatBuffer(16)
    private val meshes = HashMap<PlayerMeshKey, GpuPlayerMesh>()
    private val projection = Matrix4f()
    private val view = Matrix4f()
    private val eye = Vector3f()
    private val target = Vector3f(0f, 16f, 0f)
    private val up = Vector3f(0f, 1f, 0f)
    private val bones = Array(ModelPart.entries.size) { Matrix4f() }

    fun initialize() {
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        projectionLocation = glGetUniformLocation(program, "uProjection")
        viewLocation = glGetUniformLocation(program, "uView")
        skinLocation = glGetUniformLocation(program, "uSkin")
        ModelPart.entries.forEachIndexed { index, _ ->
            boneLocations[index] = glGetUniformLocation(program, "uBones[$index]")
        }

        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LEQUAL)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }

    fun updateSkin(model: PlayerModelGpuState, skin: PlayerSkinPixels?) {
        if (model.skin === skin) return
        if (model.texture != 0) {
            glDeleteTextures(model.texture)
            model.texture = 0
        }
        model.skin = skin
        model.meshKey = null
        if (skin == null) return

        model.texture = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, model.texture)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        val textureBuffer = BufferUtils.createByteBuffer(skin.rgba.size)
        textureBuffer.put(skin.rgba).flip()
        glTexImage2D(
            GL_TEXTURE_2D,
            0,
            GL_RGBA8,
            skin.width,
            skin.height,
            0,
            GL_RGBA,
            GL_UNSIGNED_BYTE,
            textureBuffer
        )

        model.meshKey = PlayerMeshKey(skin.slim, skin.height <= 32)
    }

    private fun mesh(key: PlayerMeshKey): GpuPlayerMesh = meshes.getOrPut(key) {
        val mesh = buildPlayerMesh(key.slim, key.legacy)
        val vertexArray = glGenVertexArrays()
        val vertexBuffer = glGenBuffers()
        glBindVertexArray(vertexArray)
        glBindBuffer(GL_ARRAY_BUFFER, vertexBuffer)
        val vertexData = BufferUtils.createFloatBuffer(mesh.vertices.size)
        vertexData.put(mesh.vertices).flip()
        glBufferData(GL_ARRAY_BUFFER, vertexData, GL_STATIC_DRAW)
        val stride = VERTEX_FLOATS * Float.SIZE_BYTES
        glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0L)
        glVertexAttribPointer(1, 2, GL_FLOAT, false, stride, 3L * Float.SIZE_BYTES)
        glVertexAttribPointer(2, 3, GL_FLOAT, false, stride, 5L * Float.SIZE_BYTES)
        glVertexAttribPointer(3, 1, GL_FLOAT, false, stride, 8L * Float.SIZE_BYTES)
        glVertexAttribPointer(4, 1, GL_FLOAT, false, stride, 9L * Float.SIZE_BYTES)
        repeat(5) { glEnableVertexAttribArray(it) }
        glBindVertexArray(0)
        GpuPlayerMesh(
            vertexArray = vertexArray,
            vertexBuffer = vertexBuffer,
            vertexCount = mesh.vertices.size / VERTEX_FLOATS,
            armPivotX = mesh.armPivotX
        )
    }

    fun render(
        model: PlayerModelGpuState,
        width: Int,
        height: Int,
        yawDeg: Float,
        pitchDeg: Float,
        walkPhaseDeg: Float,
        clearColor: RenderColor
    ) {
        glViewport(0, 0, width, height)
        glClearColor(
            clearColor.red,
            clearColor.green,
            clearColor.blue,
            1f
        )
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        val mesh = model.meshKey?.let(::mesh) ?: return
        if (model.texture == 0) return

        projection.identity().perspective(
            Math.toRadians(35.0).toFloat(),
            width.toFloat() / height,
            0.1f,
            100f
        )
        val yaw = Math.toRadians(yawDeg.toDouble()).toFloat()
        val pitch = Math.toRadians(pitchDeg.toDouble()).toFloat()
        val horizontalRadius = cos(pitch) * CAMERA_RADIUS
        eye.set(
            sin(yaw) * horizontalRadius,
            16f + sin(pitch) * CAMERA_RADIUS,
            cos(yaw) * horizontalRadius
        )
        view.identity().lookAt(eye, target, up)
        val walk = sin(Math.toRadians(walkPhaseDeg.toDouble()).toFloat()) * Math.toRadians(20.0).toFloat()
        bones[ModelPart.HEAD.ordinal].identity()
        bones[ModelPart.BODY.ordinal].identity()
        pivotRotation(bones[ModelPart.LEFT_ARM.ordinal], -mesh.armPivotX, 24f, walk)
        pivotRotation(bones[ModelPart.RIGHT_ARM.ordinal], mesh.armPivotX, 24f, -walk)
        pivotRotation(bones[ModelPart.LEFT_LEG.ordinal], -1.9f, 12f, -walk)
        pivotRotation(bones[ModelPart.RIGHT_LEG.ordinal], 1.9f, 12f, walk)

        glUseProgram(program)
        uploadMatrix(projectionLocation, projection)
        uploadMatrix(viewLocation, view)
        bones.forEachIndexed { index, matrix ->
            uploadMatrix(boneLocations[index], matrix)
        }
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, model.texture)
        glUniform1i(skinLocation, 0)
        glBindVertexArray(mesh.vertexArray)
        glDrawArrays(GL_TRIANGLES, 0, mesh.vertexCount)
        glBindVertexArray(0)
        glUseProgram(0)
    }

    fun release(model: PlayerModelGpuState) {
        if (model.texture != 0) glDeleteTextures(model.texture)
        model.texture = 0
        model.skin = null
        model.meshKey = null
    }

    override fun close() {
        meshes.values.forEach { mesh ->
            glDeleteBuffers(mesh.vertexBuffer)
            glDeleteVertexArrays(mesh.vertexArray)
        }
        meshes.clear()
        if (program != 0) glDeleteProgram(program)
        program = 0
    }

    private fun uploadMatrix(location: Int, matrix: Matrix4f) {
        matrixBuffer.clear()
        matrix.get(matrixBuffer)
        matrixBuffer.position(0)
        glUniformMatrix4fv(location, false, matrixBuffer)
    }
}

private fun pivotRotation(matrix: Matrix4f, x: Float, y: Float, angle: Float) {
    matrix.identity()
        .translate(x, y, 0f)
        .rotateX(angle)
        .translate(-x, -y, 0f)
}

private fun createProgram(vertexSource: String, fragmentSource: String): Int {
    val vertexShader = compileShader(GL_VERTEX_SHADER, vertexSource)
    val fragmentShader = compileShader(GL_FRAGMENT_SHADER, fragmentSource)
    val program = glCreateProgram()
    glAttachShader(program, vertexShader)
    glAttachShader(program, fragmentShader)
    glLinkProgram(program)
    val linked = glGetProgrami(program, GL_LINK_STATUS)
    val log = glGetProgramInfoLog(program)
    glDeleteShader(vertexShader)
    glDeleteShader(fragmentShader)
    check(linked != 0) { "Player model shader link failed: $log" }
    return program
}

private fun compileShader(type: Int, source: String): Int {
    val shader = glCreateShader(type)
    glShaderSource(shader, source)
    glCompileShader(shader)
    check(glGetShaderi(shader, GL_COMPILE_STATUS) != 0) {
        "Player model shader compile failed: ${glGetShaderInfoLog(shader)}"
    }
    return shader
}

private data class PlayerSkinPixels(
    val width: Int,
    val height: Int,
    val rgba: ByteArray,
    val slim: Boolean
) {
    companion object {
        fun from(image: ImageBitmap, slim: Boolean): PlayerSkinPixels {
            val pixels = image.toPixelMap()
            val rgba = ByteArray(image.width * image.height * 4)
            var offset = 0
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    val color = pixels[x, y]
                    rgba[offset++] = (color.red * 255).toInt().toByte()
                    rgba[offset++] = (color.green * 255).toInt().toByte()
                    rgba[offset++] = (color.blue * 255).toInt().toByte()
                    rgba[offset++] = (color.alpha * 255).toInt().toByte()
                }
            }
            return PlayerSkinPixels(image.width, image.height, rgba, slim)
        }
    }
}

private data class PlayerMesh(
    val vertices: FloatArray,
    val armPivotX: Float
)

private data class UvRect(
    val u: Float,
    val v: Float,
    val width: Float,
    val height: Float,
    val flipX: Boolean = false
)

private data class CuboidUv(
    val top: UvRect,
    val bottom: UvRect,
    val left: UvRect,
    val front: UvRect,
    val right: UvRect,
    val back: UvRect
)

private data class Face(
    val v0: Vector3f,
    val v1: Vector3f,
    val v2: Vector3f,
    val v3: Vector3f,
    val normal: Vector3f,
    val uv: UvRect,
    val shade: Float,
    val part: ModelPart
)

private enum class ModelPart {
    HEAD,
    BODY,
    LEFT_ARM,
    RIGHT_ARM,
    LEFT_LEG,
    RIGHT_LEG
}

private fun buildPlayerMesh(slim: Boolean, legacy: Boolean): PlayerMesh {
    val faces = ArrayList<Face>(72)
    val armWidth = if (slim) 3 else 4
    val armX = if (slim) 5.5f else 6f
    addPlayerLayers(faces, armWidth, armX, legacy)
    val vertices = ArrayList<Float>(faces.size * 6 * VERTEX_FLOATS)
    val atlasHeight = if (legacy) 32f else 64f
    faces.forEach { face -> appendFace(vertices, face, atlasHeight) }
    return PlayerMesh(vertices.toFloatArray(), armX)
}

private fun addPlayerLayers(
    faces: MutableList<Face>,
    armWidth: Int,
    armX: Float,
    legacy: Boolean
) {
    addCuboid(faces, Vector3f(0f, 28f, 0f), Vector3f(8f, 8f, 8f), cubeUv(0, 0, 8, 8, 8), ModelPart.HEAD)
    addCuboid(faces, Vector3f(0f, 18f, 0f), Vector3f(8f, 12f, 4f), cubeUv(16, 16, 8, 12, 4), ModelPart.BODY)
    addCuboid(faces, Vector3f(-armX, 18f, 0f), Vector3f(armWidth.toFloat(), 12f, 4f), cubeUv(40, 16, armWidth, 12, 4), ModelPart.LEFT_ARM)
    addCuboid(faces, Vector3f(armX, 18f, 0f), Vector3f(armWidth.toFloat(), 12f, 4f), if (legacy) cubeUv(40, 16, armWidth, 12, 4) else cubeUv(32, 48, armWidth, 12, 4), ModelPart.RIGHT_ARM)
    addCuboid(faces, Vector3f(-1.9f, 6f, -0.1f), Vector3f(4f, 12f, 4f), cubeUv(0, 16, 4, 12, 4), ModelPart.LEFT_LEG)
    addCuboid(faces, Vector3f(1.9f, 6f, -0.1f), Vector3f(4f, 12f, 4f), if (legacy) cubeUv(0, 16, 4, 12, 4) else cubeUv(16, 48, 4, 12, 4), ModelPart.RIGHT_LEG)

    addCuboid(faces, Vector3f(0f, 28f, 0f), Vector3f(8f, 8f, 8f), cubeUv(32, 0, 8, 8, 8), ModelPart.HEAD, 0.5f)
    if (!legacy) {
        addCuboid(faces, Vector3f(0f, 18f, 0f), Vector3f(8f, 12f, 4f), cubeUv(16, 32, 8, 12, 4), ModelPart.BODY, 0.25f)
        addCuboid(faces, Vector3f(-armX, 18f, 0f), Vector3f(armWidth.toFloat(), 12f, 4f), cubeUv(40, 32, armWidth, 12, 4), ModelPart.LEFT_ARM, 0.25f)
        addCuboid(faces, Vector3f(armX, 18f, 0f), Vector3f(armWidth.toFloat(), 12f, 4f), cubeUv(48, 48, armWidth, 12, 4), ModelPart.RIGHT_ARM, 0.25f)
        addCuboid(faces, Vector3f(-1.9f, 6f, -0.1f), Vector3f(4f, 12f, 4f), cubeUv(0, 32, 4, 12, 4), ModelPart.LEFT_LEG, 0.25f)
        addCuboid(faces, Vector3f(1.9f, 6f, -0.1f), Vector3f(4f, 12f, 4f), cubeUv(0, 48, 4, 12, 4), ModelPart.RIGHT_LEG, 0.25f)
    }
}

private fun cubeUv(u: Int, v: Int, width: Int, height: Int, depth: Int) = CuboidUv(
    top = uv(u + depth, v, width, depth),
    bottom = uv(u + width + depth, v, width, depth),
    left = uv(u, v + depth, depth, height),
    front = uv(u + depth, v + depth, width, height),
    right = uv(u + width + depth, v + depth, depth, height),
    back = uv(u + width + depth * 2, v + depth, width, height, flipX = true)
)

private fun uv(u: Int, v: Int, width: Int, height: Int, flipX: Boolean = false) =
    UvRect(u.toFloat(), v.toFloat(), width.toFloat(), height.toFloat(), flipX)

private fun addCuboid(
    out: MutableList<Face>,
    center: Vector3f,
    size: Vector3f,
    uv: CuboidUv,
    part: ModelPart,
    inflate: Float = 0f
) {
    val hx = size.x * 0.5f + inflate
    val hy = size.y * 0.5f + inflate
    val hz = size.z * 0.5f + inflate
    val left = center.x - hx
    val right = center.x + hx
    val down = center.y - hy
    val up = center.y + hy
    val back = center.z - hz
    val front = center.z + hz

    out += Face(Vector3f(left, down, front), Vector3f(right, down, front), Vector3f(right, up, front), Vector3f(left, up, front), Vector3f(0f, 0f, 1f), uv.front, 1f, part)
    out += Face(Vector3f(right, down, back), Vector3f(left, down, back), Vector3f(left, up, back), Vector3f(right, up, back), Vector3f(0f, 0f, -1f), uv.back, 0.82f, part)
    out += Face(Vector3f(left, down, back), Vector3f(left, down, front), Vector3f(left, up, front), Vector3f(left, up, back), Vector3f(-1f, 0f, 0f), uv.left, 0.9f, part)
    out += Face(Vector3f(right, down, front), Vector3f(right, down, back), Vector3f(right, up, back), Vector3f(right, up, front), Vector3f(1f, 0f, 0f), uv.right, 0.78f, part)
    out += Face(Vector3f(left, up, back), Vector3f(right, up, back), Vector3f(right, up, front), Vector3f(left, up, front), Vector3f(0f, 1f, 0f), uv.top, 1.08f, part)
    out += Face(Vector3f(left, down, front), Vector3f(right, down, front), Vector3f(right, down, back), Vector3f(left, down, back), Vector3f(0f, -1f, 0f), uv.bottom, 0.62f, part)
}

private fun appendFace(out: MutableList<Float>, face: Face, atlasHeight: Float) {
    val u0 = (if (face.uv.flipX) face.uv.u + face.uv.width else face.uv.u) / 64f
    val u1 = (if (face.uv.flipX) face.uv.u else face.uv.u + face.uv.width) / 64f
    val v0 = face.uv.v / atlasHeight
    val v1 = (face.uv.v + face.uv.height) / atlasHeight
    appendVertex(out, face.v0, u0, v1, face)
    appendVertex(out, face.v1, u1, v1, face)
    appendVertex(out, face.v2, u1, v0, face)
    appendVertex(out, face.v0, u0, v1, face)
    appendVertex(out, face.v2, u1, v0, face)
    appendVertex(out, face.v3, u0, v0, face)
}

private fun appendVertex(
    out: MutableList<Float>,
    position: Vector3f,
    u: Float,
    v: Float,
    face: Face
) {
    out += position.x
    out += position.y
    out += position.z
    out += u
    out += v
    out += face.normal.x
    out += face.normal.y
    out += face.normal.z
    out += face.part.ordinal.toFloat()
    out += face.shade
}

private const val VERTEX_FLOATS = 10
private const val CAMERA_RADIUS = 60f
private const val FRAME_INTERVAL_NANOS = 16_666_667L
private const val ROTATION_SPEED_DEG_PER_SECOND = 30f
private const val MAX_RENDER_SIDE = 480
private const val MSAA_SAMPLES = 4
private const val MAX_FRAMEBUFFER_CACHE_SIZE = 4

private const val VERTEX_SHADER = """
    #version 450 core
    layout(location = 0) in vec3 aPosition;
    layout(location = 1) in vec2 aUv;
    layout(location = 2) in vec3 aNormal;
    layout(location = 3) in float aPart;
    layout(location = 4) in float aShade;

    uniform mat4 uProjection;
    uniform mat4 uView;
    uniform mat4 uBones[6];

    out vec2 vUv;
    out float vLight;

    void main() {
        mat4 bone = uBones[int(aPart + 0.5)];
        vec4 worldPosition = bone * vec4(aPosition, 1.0);
        vec3 normal = normalize(mat3(bone) * aNormal);
        vec3 lightDirection = normalize(vec3(0.35, 0.85, 0.75));
        vLight = aShade * (0.72 + max(dot(normal, lightDirection), 0.0) * 0.32);
        vUv = aUv;
        gl_Position = uProjection * uView * worldPosition;
    }
"""

private const val FRAGMENT_SHADER = """
    #version 450 core
    in vec2 vUv;
    in float vLight;

    uniform sampler2D uSkin;
    out vec4 fragColor;

    void main() {
        vec4 color = texture(uSkin, vUv);
        if (color.a < 0.05) discard;
        fragColor = vec4(color.rgb * vLight, color.a);
    }
"""
