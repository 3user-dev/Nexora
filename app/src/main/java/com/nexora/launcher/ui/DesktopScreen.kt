package com.nexora.launcher.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nexora.launcher.DesktopState
import com.nexora.launcher.NexoraViewModel
import com.nexora.launcher.core.Keysyms
import com.nexora.launcher.core.RfbClient
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SENTINEL = "​"
private const val LONG_PRESS_MS = 500L
private const val SCROLL_STEP_PX = 40f

@Composable
fun DesktopScreen(vm: NexoraViewModel) {
    val context = LocalContext.current
    val view = LocalView.current

    BackHandler { vm.closeDesktopView() }

    // Landscape, full screen, screen stays on while the desktop is visible.
    DisposableEffect(Unit) {
        val activity = context as? Activity
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val state = vm.desktopState) {
            DesktopState.Running -> DesktopSurface(vm)
            is DesktopState.Starting -> StatusPanel(
                title = state.message,
                body = "The first start can take up to a minute.",
                showSpinner = true,
                onBack = { vm.closeDesktopView() },
                onRetry = null,
            )
            is DesktopState.Failed -> StatusPanel(
                title = "Desktop problem",
                body = state.reason,
                showSpinner = false,
                onBack = { vm.closeDesktopView() },
                onRetry = { vm.startDesktop() },
            )
            DesktopState.Stopped -> LaunchedEffect(Unit) { vm.closeDesktopView() }
        }
    }
}

@Composable
private fun StatusPanel(
    title: String,
    body: String,
    showSpinner: Boolean,
    onBack: () -> Unit,
    onRetry: (() -> Unit)?,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        if (showSpinner) CircularProgressIndicator(color = NexRed)
        Text(title, color = if (showSpinner) Color.White else NexRed, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(body, color = NexMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ToolChip("Back", onClick = onBack)
            if (onRetry != null) ToolChip("Retry", highlighted = true, onClick = onRetry)
        }
    }
}

@Composable
private fun DesktopSurface(vm: NexoraViewModel) {
    val rfb = vm.display ?: return
    val bitmap = rfb.bitmap ?: return
    val image = remember(bitmap) { bitmap.asImageBitmap() }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var field by remember { mutableStateOf(TextFieldValue(SENTINEL, TextRange(SENTINEL.length))) }
    var ctrl by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }
    var toolbarOpen by remember { mutableStateOf(true) }

    // Presses one key, wrapped in Ctrl/Alt if those toggles are on.
    fun pressKey(keysym: Int) {
        if (ctrl) rfb.sendKey(Keysyms.CONTROL_L, true)
        if (alt) rfb.sendKey(Keysyms.ALT_L, true)
        rfb.sendKey(keysym, true)
        rfb.sendKey(keysym, false)
        if (alt) rfb.sendKey(Keysyms.ALT_L, false)
        if (ctrl) rfb.sendKey(Keysyms.CONTROL_L, false)
        ctrl = false
        alt = false
    }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(rfb) { handleTouch(rfb) }
        ) {
            @Suppress("UNUSED_VARIABLE")
            val tick = vm.frameTick // reading it makes this canvas redraw on every new frame
            val scale = minOf(size.width / image.width, size.height / image.height)
            val w = (image.width * scale).roundToInt()
            val h = (image.height * scale).roundToInt()
            drawImage(
                image = image,
                dstOffset = IntOffset(((size.width - w) / 2f).roundToInt(), ((size.height - h) / 2f).roundToInt()),
                dstSize = IntSize(w, h),
                filterQuality = FilterQuality.Low,
            )
        }

        // Invisible text field that receives the on-screen keyboard's input.
        BasicTextField(
            value = field,
            onValueChange = { new ->
                val text = new.text
                when {
                    text.length > SENTINEL.length ->
                        text.substring(SENTINEL.length).forEach { pressKey(Keysyms.fromChar(it)) }
                    text.length < SENTINEL.length -> pressKey(Keysyms.BACKSPACE)
                }
                field = TextFieldValue(SENTINEL, TextRange(SENTINEL.length))
            },
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { e ->
                    val sym = hardwareKeysym(e.key)
                    if (sym == null) {
                        false
                    } else {
                        when (e.type) {
                            KeyEventType.KeyDown -> rfb.sendKey(sym, true)
                            KeyEventType.KeyUp -> rfb.sendKey(sym, false)
                            else -> Unit
                        }
                        true
                    }
                },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { pressKey(Keysyms.RETURN) }),
        )

        // Toolbar
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolChip("☰", onClick = { toolbarOpen = !toolbarOpen })
            if (toolbarOpen) {
                ToolChip(onClick = { vm.closeDesktopView() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to launcher", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                ToolChip(onClick = {
                    focusRequester.requestFocus()
                    keyboard?.show()
                }) {
                    Icon(Icons.Filled.Keyboard, contentDescription = "Keyboard", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                ToolChip("Esc", onClick = { pressKey(Keysyms.ESCAPE) })
                ToolChip("Tab", onClick = { pressKey(Keysyms.TAB) })
                ToolChip("Ctrl", highlighted = ctrl, onClick = { ctrl = !ctrl })
                ToolChip("Alt", highlighted = alt, onClick = { alt = !alt })
                ToolChip("←", onClick = { pressKey(Keysyms.LEFT) })
                ToolChip("↑", onClick = { pressKey(Keysyms.UP) })
                ToolChip("↓", onClick = { pressKey(Keysyms.DOWN) })
                ToolChip("→", onClick = { pressKey(Keysyms.RIGHT) })
            }
        }
    }
}

@Composable
private fun ToolChip(
    label: String? = null,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    content: (@Composable () -> Unit)? = null,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlighted) NexRed else Color(0xCC17090B))
            .border(1.dp, NexDarkRed, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (content != null) content() else Text(label ?: "", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun hardwareKeysym(key: Key): Int? = when (key) {
    Key.Backspace -> Keysyms.BACKSPACE
    Key.Enter, Key.NumPadEnter -> Keysyms.RETURN
    Key.Escape -> Keysyms.ESCAPE
    Key.Tab -> Keysyms.TAB
    Key.Delete -> Keysyms.DELETE
    Key.DirectionLeft -> Keysyms.LEFT
    Key.DirectionRight -> Keysyms.RIGHT
    Key.DirectionUp -> Keysyms.UP
    Key.DirectionDown -> Keysyms.DOWN
    Key.MoveHome -> Keysyms.HOME
    Key.MoveEnd -> Keysyms.END
    Key.PageUp -> Keysyms.PAGE_UP
    Key.PageDown -> Keysyms.PAGE_DOWN
    else -> null
}

/**
 * Touch → mouse:
 *  tap = left click, drag = left-button drag, long press = right click,
 *  two-finger drag up/down = mouse wheel.
 */
private suspend fun PointerInputScope.handleTouch(rfb: RfbClient) {
    val slop = viewConfiguration.touchSlop

    fun toScreen(p: Offset): Pair<Int, Int> {
        val fw = rfb.width.toFloat().coerceAtLeast(1f)
        val fh = rfb.height.toFloat().coerceAtLeast(1f)
        val scale = minOf(size.width / fw, size.height / fh)
        val ox = (size.width - fw * scale) / 2f
        val oy = (size.height - fh * scale) / 2f
        val x = ((p.x - ox) / scale).toInt().coerceIn(0, (rfb.width - 1).coerceAtLeast(0))
        val y = ((p.y - oy) / scale).toInt().coerceIn(0, (rfb.height - 1).coerceAtLeast(0))
        return x to y
    }

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val startTime = System.currentTimeMillis()
        val startPos = down.position
        var lastPos = startPos
        var dragging = false
        var scrolling = false
        var longPressed = false
        var scrollAnchor = 0f

        while (true) {
            val canLongPress = !dragging && !scrolling && !longPressed
            val event = if (canLongPress) {
                val remaining = (LONG_PRESS_MS - (System.currentTimeMillis() - startTime)).coerceAtLeast(1L)
                withTimeoutOrNull(remaining) { awaitPointerEvent() }
            } else {
                awaitPointerEvent()
            }

            if (event == null) {
                // Held still long enough: right click.
                longPressed = true
                val (x, y) = toScreen(lastPos)
                rfb.sendPointer(x, y, 0)
                rfb.sendPointer(x, y, 4)
                rfb.sendPointer(x, y, 0)
                continue
            }

            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break

            if (pressed.size >= 2) {
                val avgY = pressed.map { it.position.y }.average().toFloat()
                if (!scrolling) {
                    scrolling = true
                    scrollAnchor = avgY
                } else {
                    val dy = avgY - scrollAnchor
                    if (abs(dy) >= SCROLL_STEP_PX) {
                        val steps = (abs(dy) / SCROLL_STEP_PX).toInt()
                        val button = if (dy < 0) 16 else 8 // finger up = wheel down
                        val (x, y) = toScreen(pressed[0].position)
                        repeat(steps) {
                            rfb.sendPointer(x, y, button)
                            rfb.sendPointer(x, y, 0)
                        }
                        scrollAnchor += steps * SCROLL_STEP_PX * (if (dy < 0) -1f else 1f)
                    }
                }
            } else if (!scrolling && !longPressed) {
                lastPos = pressed[0].position
                if (!dragging && (lastPos - startPos).getDistance() > slop) {
                    dragging = true
                    val (sx, sy) = toScreen(startPos)
                    rfb.sendPointer(sx, sy, 0)
                    rfb.sendPointer(sx, sy, 1)
                }
                if (dragging) {
                    val (x, y) = toScreen(lastPos)
                    rfb.sendPointer(x, y, 1)
                }
            }
            event.changes.forEach { it.consume() }
        }

        if (dragging) {
            val (x, y) = toScreen(lastPos)
            rfb.sendPointer(x, y, 0)
        } else if (!scrolling && !longPressed) {
            val (x, y) = toScreen(startPos)
            rfb.sendPointer(x, y, 0)
            rfb.sendPointer(x, y, 1)
            rfb.sendPointer(x, y, 0)
        }
    }
}
