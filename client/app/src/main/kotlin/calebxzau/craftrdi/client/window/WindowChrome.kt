package calebxzau.craftrdi.client.window

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.app.AppIcons
import calebxzau.craftrdi.client.app.IconFontFamily
import calebxzau.craftrdi.client.app.UIFontFamily
import calebxzau.craftrdi.client.play.PlaySession
import calebxzau.craftrdi.client.ui.PlayerHeadButton
import calebxzau.craftrdi.client.ui.RDropdownMenuItem
import calebxzau.craftrdi.client.ui.SimpleTooltip
import calebxzau.craftrdi.client.ui.displayName
import calebxzau.craftrdi.client.ui.rememberIconImage
import calebxzau.craftrdi.client.ui.rememberSkinImage
import calebxzau.craftrdi.client.util.baseRoundCornerRadius
import org.koin.compose.koinInject
import java.awt.Cursor
import java.awt.Dimension
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Window
import java.util.UUID
import kotlin.math.abs

private val TitleBarHeight = 40.dp
private val WindowButtonWidth = 46.dp
private val EdgeResizeThickness = 6.dp
private val CornerResizeSize = 10.dp

private val TitleBarBackground = Color(0xFFF7F8FA)
private val TitleBarDivider = Color(0xFFE1E4EA)
private val TitleTextColor = Color(0xFF171A1F)
private val WindowButtonColor = Color(0xFF3F4652)
private val WindowButtonHover = Color(0xFFE9ECF2)
private val CloseButtonHover = Color(0xFFE81123)
private val ChromeIconButtonSize = 28.dp

@Composable
fun FrameWindowScope.WindowChrome(
    windowState: WindowState,
    minimumSize: Dimension,
    onCloseRequest: () -> Unit,
    onOpenHome: () -> Unit,
    onOpenSettings: () -> Unit,
    playSessions: List<PlaySession>,
    onOpenPlay: (UUID) -> Unit,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onOpenPersonalInfo: () -> Unit,
    content: @Composable () -> Unit
) {
    val accountSessionStore = koinInject<AccountSessionStore>()
    val accountSession by accountSessionStore.session.collectAsState()
    val showAuthenticatedActions = accountSession != null
    val skinUrl = accountSession?.account?.cloth?.skin
    val skinImage = if (skinUrl == null) null else rememberSkinImage(skinUrl)
    val windowShape = if (windowState.placement == WindowPlacement.Floating) {
        RoundedCornerShape(baseRoundCornerRadius)
    } else {
        RectangleShape
    }

    DisposableEffect(window, minimumSize) {
        window.minimumSize = minimumSize
        onDispose {}
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(windowShape)
            .background(Color.White)
    ) {
        Column(Modifier.fillMaxSize()) {
            TitleBar(
                window = window,
                windowState = windowState,
                accountName = accountSession?.account?.name ?: "请登录",
                skinImage = skinImage,
                showAuthenticatedActions = showAuthenticatedActions,
                onCloseRequest = onCloseRequest,
                onOpenHome = onOpenHome,
                onOpenSettings = onOpenSettings,
                playSessions = playSessions,
                onOpenPlay = onOpenPlay,
                onLogin = onLogin,
                onLogout = onLogout,
                onOpenPersonalInfo = onOpenPersonalInfo,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                content()
            }
        }

        if (windowState.placement == WindowPlacement.Floating) {
            ResizeOverlay(window)
        }
    }
}

@Composable
private fun TitleBar(
    window: Window,
    windowState: WindowState,
    accountName: String,
    skinImage: ImageBitmap?,
    showAuthenticatedActions: Boolean,
    onCloseRequest: () -> Unit,
    onOpenHome: () -> Unit,
    onOpenSettings: () -> Unit,
    playSessions: List<PlaySession>,
    onOpenPlay: (UUID) -> Unit,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onOpenPersonalInfo: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(TitleBarHeight)
            .background(TitleBarBackground)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .titleBarGestures(window, windowState)
                        .padding(start = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = buildAnnotatedString {
                            append("craft")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                append("rdi")
                            }
                        },
                        color = TitleTextColor,
                        fontFamily = UIFontFamily,
                        fontSize = 18.sp
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))
                ChromeIconButton(
                    icon = "\uF015",
                    description = "主页",
                    onClick = onOpenHome
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .titleBarGestures(window, windowState)
                )
            }
            if (showAuthenticatedActions) {
                Row(
                    modifier = Modifier.padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {

                    ChromeIconButton(
                        icon = "\uF0E0",
                        description = "邮件"
                    )

                }
            }
            Row(
                modifier = Modifier.padding(end = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaySessionMenu(playSessions, onOpenPlay)
                TaskMenuButton()
                ChromeIconButton(
                    icon = AppIcons.Settings,
                    description = "设置",
                    onClick = onOpenSettings,
                )
            }
            Box(
                modifier = Modifier
                    .widthIn(max = 180.dp)
                    .padding(horizontal = 10.dp,)
            ) {
                AccountMenu(
                    accountName = accountName,
                    skinImage = skinImage,
                    isLoggedIn = showAuthenticatedActions,
                    onLogin = onLogin,
                    onLogout = onLogout,
                    onOpenPersonalInfo = onOpenPersonalInfo,
                )
            }
            WindowButton(
                icon = AppIcons.Minimize,
                description = "最小化",
                onClick = { windowState.isMinimized = true }
            )
            WindowButton(
                icon = if (windowState.placement == WindowPlacement.Maximized) {
                    AppIcons.Restore
                } else {
                    AppIcons.Maximize
                },
                description = if (windowState.placement == WindowPlacement.Maximized) {
                    "还原"
                } else {
                    "最大化"
                },
                onClick = windowState::toggleMaximized
            )
            WindowButton(
                icon = AppIcons.Power,
                description = "关闭",
                closeButton = true,
                onClick = onCloseRequest
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(1.dp)
                .background(TitleBarDivider)
        )
    }
}

@Composable
private fun PlaySessionMenu(
    sessions: List<PlaySession>,
    onOpenPlay: (UUID) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        ChromeIconButton(
            icon = "\uDB80\uDF73",
            description = "运行中MC",
            onClick = { expanded = true },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            offset = DpOffset(0.dp, 12.dp),
        ) {
            if (sessions.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("没有运行MC") },
                    onClick = {},
                    enabled = false,
                )
            } else {
                sessions.asReversed().forEach { session ->
                    val modpack by session.modpack.collectAsState()
                    val status by session.status.collectAsState()
                    val icon = rememberIconImage(modpack.iconUrl, modpack.mcVer.icon)
                    DropdownMenuItem(
                        text = {
                            Column(Modifier.widthIn(min = 180.dp, max = 240.dp)) {
                                Text(
                                    text = modpack.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = status.displayName(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        leadingIcon = {
                            if (icon == null) {
                                Box(
                                    Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            } else {
                                Image(
                                    bitmap = icon,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(6.dp)),
                                )
                            }
                        },
                        onClick = {
                            expanded = false
                            onOpenPlay(session.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ChromeIconButton(
    icon: String,
    description: String,
    onClick: () -> Unit = {}
) {
    SimpleTooltip(description) {
        Surface(
            onClick = onClick,
            modifier = Modifier.size(ChromeIconButtonSize),
            shape = CircleShape,
            contentColor = Color.Black,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = icon,
                    fontFamily = IconFontFamily,
                    fontSize = 15.sp,
                    color = Color.Black,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun AccountMenu(
    accountName: String,
    skinImage: ImageBitmap?,
    isLoggedIn: Boolean,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onOpenPersonalInfo: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    if (!isLoggedIn) {
        PlayerHeadButton(
            name = accountName,
            skinImage = skinImage,
            avatarSize = 24.dp,
            showName = true,
            onClick = onLogin,
        )
        return
    }

    Box {
        PlayerHeadButton(
            name = accountName,
            skinImage = skinImage,
            avatarSize = 24.dp,
            showName = true,
            onClick = { expanded = true }
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            offset = DpOffset(0.dp, 12.dp),
        ) {
            RDropdownMenuItem(
                icon = "\uF007",
                text = "个人信息",
                onClick = {
                    expanded = false
                    onOpenPersonalInfo()
                }
            )
            RDropdownMenuItem(
                icon = "\uF2F5",
                text = "退出登录",
                onClick = {
                    expanded = false
                    onLogout()
                }
            )
        }
    }
}

@Composable
private fun WindowButton(
    icon: String,
    description: String,
    closeButton: Boolean = false,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val background = when {
        !hovered -> Color.Transparent
        closeButton -> CloseButtonHover
        else -> WindowButtonHover
    }
    val iconColor = if (hovered && closeButton) Color.White else WindowButtonColor

    SimpleTooltip(description) {
        Box(
            modifier = Modifier
                .size(WindowButtonWidth, TitleBarHeight)
                .background(background)
                .hoverable(interactionSource)
                .pointerInput(onClick) {
                    detectTapGestures {
                        onClick()
                    }
                }
                .semantics {
                    contentDescription = description
                    role = Role.Button
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = icon,
                color = iconColor,
                fontFamily = IconFontFamily,
                fontSize = 14.sp
            )
        }
    }
}

private fun Modifier.titleBarGestures(
    window: Window,
    windowState: WindowState
) = pointerInput(window, windowState) {
    var initialMousePosition = Point()
    var initialWindowPosition = Point()
    var dragging = false
    var moved = false
    var lastClickAt = 0L

    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.first()
            val mousePosition = mousePositionOnScreen()
            val pressed = !change.previousPressed && change.pressed
            val released = change.previousPressed && !change.pressed

            if (pressed && mousePosition != null) {
                initialMousePosition = mousePosition
                initialWindowPosition = Point(window.x, window.y)
                dragging = windowState.placement == WindowPlacement.Floating
                moved = false
            }

            if (
                dragging &&
                event.type == PointerEventType.Move &&
                event.buttons.isPrimaryPressed &&
                mousePosition != null
            ) {
                val deltaX = mousePosition.x - initialMousePosition.x
                val deltaY = mousePosition.y - initialMousePosition.y
                if (abs(deltaX) > 2 || abs(deltaY) > 2) {
                    moved = true
                }
                window.setLocation(
                    initialWindowPosition.x + deltaX,
                    initialWindowPosition.y + deltaY
                )
            }

            if (released) {
                dragging = false
                if (!moved) {
                    val now = System.currentTimeMillis()
                    if (now - lastClickAt <= 400) {
                        windowState.toggleMaximized()
                        lastClickAt = 0L
                    } else {
                        lastClickAt = now
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.ResizeOverlay(window: Window) {
    Box(Modifier.fillMaxSize()) {
        ResizeArea(
            direction = ResizeDirection.Left,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(EdgeResizeThickness)
                .fillMaxHeight(),
            window = window
        )
        ResizeArea(
            direction = ResizeDirection.Right,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(EdgeResizeThickness)
                .fillMaxHeight(),
            window = window
        )
        ResizeArea(
            direction = ResizeDirection.Top,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(EdgeResizeThickness),
            window = window
        )
        ResizeArea(
            direction = ResizeDirection.Bottom,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(EdgeResizeThickness),
            window = window
        )
        ResizeArea(
            direction = ResizeDirection.TopLeft,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(CornerResizeSize),
            window = window
        )
        ResizeArea(
            direction = ResizeDirection.TopRight,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(CornerResizeSize),
            window = window
        )
        ResizeArea(
            direction = ResizeDirection.BottomLeft,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .size(CornerResizeSize),
            window = window
        )
        ResizeArea(
            direction = ResizeDirection.BottomRight,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(CornerResizeSize),
            window = window
        )
    }
}

@Composable
private fun ResizeArea(
    direction: ResizeDirection,
    modifier: Modifier,
    window: Window
) {
    Box(
        modifier = modifier
            .pointerHoverIcon(PointerIcon(Cursor(direction.cursor)))
            .resizeOnDrag(window, direction)
    )
}

private fun Modifier.resizeOnDrag(
    window: Window,
    direction: ResizeDirection
) = pointerInput(window, direction) {
    var initialMousePosition = Point()
    var initialWindowPosition = Point()
    var initialWindowSize = Dimension()
    var resizing = false

    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.first()
            val mousePosition = mousePositionOnScreen()
            val pressed = !change.previousPressed && change.pressed

            if (pressed && mousePosition != null) {
                initialMousePosition = mousePosition
                initialWindowPosition = Point(window.x, window.y)
                initialWindowSize = Dimension(window.width, window.height)
                resizing = true
            }

            if (!event.buttons.isPrimaryPressed || mousePosition == null) {
                resizing = false
            }

            if (resizing && event.type == PointerEventType.Move && mousePosition != null) {
                resizeWindow(
                    window = window,
                    direction = direction,
                    initialMousePosition = initialMousePosition,
                    initialWindowPosition = initialWindowPosition,
                    initialWindowSize = initialWindowSize,
                    mousePosition = mousePosition
                )
            }
        }
    }
}

private fun resizeWindow(
    window: Window,
    direction: ResizeDirection,
    initialMousePosition: Point,
    initialWindowPosition: Point,
    initialWindowSize: Dimension,
    mousePosition: Point
) {
    val deltaX = mousePosition.x - initialMousePosition.x
    val deltaY = mousePosition.y - initialMousePosition.y
    var x = initialWindowPosition.x
    var y = initialWindowPosition.y
    var width = initialWindowSize.width
    var height = initialWindowSize.height

    if (direction.left) {
        width = (initialWindowSize.width - deltaX).coerceAtLeast(window.minimumSize.width)
        x = initialWindowPosition.x + initialWindowSize.width - width
    } else if (direction.right) {
        width = (initialWindowSize.width + deltaX).coerceAtLeast(window.minimumSize.width)
    }

    if (direction.top) {
        height = (initialWindowSize.height - deltaY).coerceAtLeast(window.minimumSize.height)
        y = initialWindowPosition.y + initialWindowSize.height - height
    } else if (direction.bottom) {
        height = (initialWindowSize.height + deltaY).coerceAtLeast(window.minimumSize.height)
    }

    window.setBounds(x, y, width, height)
}

private fun WindowState.toggleMaximized() {
    placement = if (placement == WindowPlacement.Maximized) {
        WindowPlacement.Floating
    } else {
        WindowPlacement.Maximized
    }
}

private fun mousePositionOnScreen(): Point? = MouseInfo.getPointerInfo()?.location

private enum class ResizeDirection(
    val cursor: Int,
    val left: Boolean = false,
    val top: Boolean = false,
    val right: Boolean = false,
    val bottom: Boolean = false
) {
    Left(Cursor.W_RESIZE_CURSOR, left = true),
    Right(Cursor.E_RESIZE_CURSOR, right = true),
    Top(Cursor.N_RESIZE_CURSOR, top = true),
    Bottom(Cursor.S_RESIZE_CURSOR, bottom = true),
    TopLeft(Cursor.NW_RESIZE_CURSOR, left = true, top = true),
    TopRight(Cursor.NE_RESIZE_CURSOR, top = true, right = true),
    BottomLeft(Cursor.SW_RESIZE_CURSOR, left = true, bottom = true),
    BottomRight(Cursor.SE_RESIZE_CURSOR, right = true, bottom = true)
}
