package com.godbeast.datamonitor.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Transition kinds supported by the Nitro Theme Transition engine.
 */
enum class ThemeTransitionKind(val key: String) {
    NONE("NONE"),
    CIRCULAR_REVEAL("CIRCULAR_REVEAL"),
    CIRCULAR_REVEAL_INVERSE("CIRCULAR_REVEAL_INVERSE"),
    IRIS_HEXAGON("IRIS_HEXAGON"),
    IRIS_DIAMOND("IRIS_DIAMOND"),
    WIPE_RIGHT("WIPE_RIGHT"),
    WIPE_DOWN("WIPE_DOWN"),
    SPLIT("SPLIT"),
    BARN_DOOR("BARN_DOOR"),
    BLINDS("BLINDS"),
    RIPPLE("RIPPLE"),
    STRIPES("STRIPES"),
    FADE("FADE"),
    ZOOM("ZOOM"),
    RANDOM("RANDOM");

    companion object {
        val concreteKinds = listOf(
            CIRCULAR_REVEAL,
            CIRCULAR_REVEAL_INVERSE,
            IRIS_HEXAGON,
            IRIS_DIAMOND,
            WIPE_RIGHT,
            WIPE_DOWN,
            SPLIT,
            BARN_DOOR,
            BLINDS,
            RIPPLE,
            STRIPES,
            FADE,
            ZOOM
        )

        fun fromKey(key: String?): ThemeTransitionKind {
            return entries.find { it.key.equals(key, ignoreCase = true) } ?: CIRCULAR_REVEAL
        }
    }
}

/**
 * Controller interface exposed via [LocalThemeTransition].
 */
interface ThemeTransitionController {
    val isTransitioning: Boolean get() = false

    fun startTransition(
        origin: Offset? = null,
        kind: ThemeTransitionKind? = null,
        durationMs: Int = 550,
        onChange: () -> Unit
    )
}

val LocalThemeTransition = staticCompositionLocalOf<ThemeTransitionController> {
    object : ThemeTransitionController {
        override fun startTransition(
            origin: Offset?,
            kind: ThemeTransitionKind?,
            durationMs: Int,
            onChange: () -> Unit
        ) {
            onChange()
        }
    }
}

private data class ThemeSnapshot(
    val image: ImageBitmap,
    val origin: Offset,
    val kind: ThemeTransitionKind,
)

@Composable
fun ThemeTransitionContainer(
    defaultKind: ThemeTransitionKind = ThemeTransitionKind.CIRCULAR_REVEAL,
    onTransitionStateChanged: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val contentGraphicsLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val currentKind by rememberUpdatedState(defaultKind)
    val notifyState by rememberUpdatedState(onTransitionStateChanged)
    val progress = remember { Animatable(0f) }
    var snapshot by remember { mutableStateOf<ThemeSnapshot?>(null) }

    val controller = remember(contentGraphicsLayer, scope) {
        object : ThemeTransitionController {
            private var activeJob: Job? = null

            override val isTransitioning: Boolean
                get() = snapshot != null

            private fun clearOverlay() {
                activeJob = null
                if (snapshot != null) {
                    snapshot = null
                    notifyState(false)
                }
            }

            override fun startTransition(
                origin: Offset?,
                kind: ThemeTransitionKind?,
                durationMs: Int,
                onChange: () -> Unit,
            ) {
                val requestedKind = kind ?: currentKind
                val previous = activeJob
                if (requestedKind == ThemeTransitionKind.NONE || contentGraphicsLayer.size == IntSize.Zero) {
                    previous?.cancel()
                    clearOverlay()
                    onChange()
                    return
                }

                // Transfer ownership before cancellation, even if capture completes synchronously.
                val next = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val image = try {
                            contentGraphicsLayer.toImageBitmap()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // The layer can become unavailable during a window resize.
                            ensureActive()
                            onChange()
                            return@launch
                        }
                        ensureActive()
                        progress.snapTo(0f)
                        val wasTransitioning = isTransitioning
                        snapshot = ThemeSnapshot(
                            image,
                            origin ?: Offset(image.width / 2f, image.height / 2f),
                            if (requestedKind == ThemeTransitionKind.RANDOM) {
                                ThemeTransitionKind.concreteKinds.random()
                            } else requestedKind,
                        )
                        if (!wasTransitioning) notifyState(true)
                        onChange()

                        // Keep the old frame opaque until the new palette and layout have settled.
                        withFrameNanos { }
                        withFrameNanos { }
                        progress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
                        )
                    } finally {
                        if (activeJob === coroutineContext[Job]) clearOverlay()
                    }
                }
                activeJob = next
                previous?.cancel()
                next.start()
            }
        }
    }

    CompositionLocalProvider(LocalThemeTransition provides controller) {
        Box(Modifier.fillMaxSize()) {
            // Record only live content, so a second tap never captures the previous overlay.
            Box(
                Modifier.fillMaxSize().drawWithContent {
                    contentGraphicsLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(contentGraphicsLayer)
                },
            ) {
                content()
            }
            snapshot?.let { frame ->
                ThemeTransitionOverlay(
                    snapshot = frame.image,
                    origin = frame.origin,
                    kind = frame.kind,
                    progress = { progress.value },
                    // Isolate overlay invalidations from the layer recording live content.
                    modifier = Modifier.fillMaxSize().graphicsLayer(),
                )
            }
        }
    }
}

@Composable
fun ThemeTransitionOverlay(
    snapshot: ImageBitmap,
    origin: Offset,
    kind: ThemeTransitionKind,
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    val reusablePath = remember { Path() }

    Canvas(modifier = modifier) {
        val p = progress().coerceIn(0f, 1f)
        if (p >= 1f) return@Canvas

        val w = size.width
        val h = size.height
        val dstSize = IntSize(w.toInt(), h.toInt())

        when (kind) {
            ThemeTransitionKind.NONE -> Unit

            ThemeTransitionKind.CIRCULAR_REVEAL, ThemeTransitionKind.RANDOM -> {
                val maxRadius = hypot(maxOf(origin.x, w - origin.x), maxOf(origin.y, h - origin.y))
                val currentRadius = p * maxRadius
                reusablePath.reset()
                reusablePath.fillType = PathFillType.EvenOdd
                reusablePath.addRect(Rect(0f, 0f, w, h))
                reusablePath.addOval(Rect(center = origin, radius = currentRadius))
                clipPath(reusablePath) {
                    drawImage(snapshot, dstSize = dstSize)
                }
            }

            ThemeTransitionKind.CIRCULAR_REVEAL_INVERSE -> {
                val maxRadius = hypot(maxOf(origin.x, w - origin.x), maxOf(origin.y, h - origin.y))
                val currentRadius = (1f - p) * maxRadius
                reusablePath.reset()
                reusablePath.fillType = PathFillType.NonZero
                reusablePath.addOval(Rect(center = origin, radius = currentRadius))
                clipPath(reusablePath) {
                    drawImage(snapshot, dstSize = dstSize)
                }
            }

            ThemeTransitionKind.IRIS_HEXAGON -> {
                val maxRadius = hypot(maxOf(origin.x, w - origin.x), maxOf(origin.y, h - origin.y)) * 1.15f
                val radius = p * maxRadius
                reusablePath.reset()
                reusablePath.fillType = PathFillType.EvenOdd
                reusablePath.addRect(Rect(0f, 0f, w, h))
                for (i in 0 until 6) {
                    val angle = (i * 60f) * (PI / 180f)
                    val px = origin.x + radius * cos(angle).toFloat()
                    val py = origin.y + radius * sin(angle).toFloat()
                    if (i == 0) reusablePath.moveTo(px, py) else reusablePath.lineTo(px, py)
                }
                reusablePath.close()
                clipPath(reusablePath) {
                    drawImage(snapshot, dstSize = dstSize)
                }
            }

            ThemeTransitionKind.IRIS_DIAMOND -> {
                val maxRadius = hypot(maxOf(origin.x, w - origin.x), maxOf(origin.y, h - origin.y)) * 1.4f
                val radius = p * maxRadius
                reusablePath.reset()
                reusablePath.fillType = PathFillType.EvenOdd
                reusablePath.addRect(Rect(0f, 0f, w, h))
                reusablePath.moveTo(origin.x, origin.y - radius)
                reusablePath.lineTo(origin.x + radius, origin.y)
                reusablePath.lineTo(origin.x, origin.y + radius)
                reusablePath.lineTo(origin.x - radius, origin.y)
                reusablePath.close()
                clipPath(reusablePath) {
                    drawImage(snapshot, dstSize = dstSize)
                }
            }

            ThemeTransitionKind.WIPE_RIGHT -> {
                val currentX = p * w
                clipRect(left = currentX, top = 0f, right = w, bottom = h) {
                    drawImage(snapshot, dstSize = dstSize)
                }
            }

            ThemeTransitionKind.WIPE_DOWN -> {
                val currentY = p * h
                clipRect(left = 0f, top = currentY, right = w, bottom = h) {
                    drawImage(snapshot, dstSize = dstSize)
                }
            }

            ThemeTransitionKind.SPLIT -> {
                val halfH = h / 2f
                val offset = p * halfH
                val alpha = 1f - (p * 0.4f)
                clipRect(left = 0f, top = 0f, right = w, bottom = halfH - offset) {
                    withTransform({ translate(0f, -offset) }) {
                        drawImage(snapshot, dstSize = dstSize, alpha = alpha)
                    }
                }
                clipRect(left = 0f, top = halfH + offset, right = w, bottom = h) {
                    withTransform({ translate(0f, offset) }) {
                        drawImage(snapshot, dstSize = dstSize, alpha = alpha)
                    }
                }
            }

            ThemeTransitionKind.BARN_DOOR -> {
                val halfW = w / 2f
                val offset = p * halfW
                val alpha = 1f - (p * 0.4f)
                clipRect(left = 0f, top = 0f, right = halfW - offset, bottom = h) {
                    withTransform({ translate(-offset, 0f) }) {
                        drawImage(snapshot, dstSize = dstSize, alpha = alpha)
                    }
                }
                clipRect(left = halfW + offset, top = 0f, right = w, bottom = h) {
                    withTransform({ translate(offset, 0f) }) {
                        drawImage(snapshot, dstSize = dstSize, alpha = alpha)
                    }
                }
            }

            ThemeTransitionKind.BLINDS -> {
                val bandCount = 8
                val bandHeight = h / bandCount
                val currentBandHeight = bandHeight * (1f - p)
                for (i in 0 until bandCount) {
                    val top = i * bandHeight + (bandHeight - currentBandHeight) / 2f
                    val bottom = top + currentBandHeight
                    clipRect(left = 0f, top = top, right = w, bottom = bottom) {
                        drawImage(snapshot, dstSize = dstSize)
                    }
                }
            }

            ThemeTransitionKind.STRIPES -> {
                val bandCount = 10
                val bandHeight = h / bandCount
                for (i in 0 until bandCount) {
                    val top = i * bandHeight
                    val bottom = top + bandHeight
                    val direction = if (i % 2 == 0) -1f else 1f
                    val shiftX = direction * p * w
                    clipRect(left = 0f, top = top, right = w, bottom = bottom) {
                        withTransform({ translate(shiftX, 0f) }) {
                            drawImage(snapshot, dstSize = dstSize, alpha = 1f - p * 0.3f)
                        }
                    }
                }
            }

            ThemeTransitionKind.RIPPLE -> {
                val maxRadius = hypot(maxOf(origin.x, w - origin.x), maxOf(origin.y, h - origin.y))
                val ringRadius = p * maxRadius
                reusablePath.reset()
                reusablePath.fillType = PathFillType.EvenOdd
                reusablePath.addRect(Rect(0f, 0f, w, h))
                reusablePath.addOval(Rect(center = origin, radius = ringRadius))
                clipPath(reusablePath) {
                    drawImage(snapshot, dstSize = dstSize, alpha = 1f - (p * 0.3f))
                }
            }

            ThemeTransitionKind.FADE -> {
                drawImage(
                    image = snapshot,
                    dstSize = dstSize,
                    alpha = 1f - p,
                )
            }

            ThemeTransitionKind.ZOOM -> {
                val scale = 1f + (p * 0.18f)
                val alpha = (1f - p).coerceIn(0f, 1f)
                withTransform({
                    scale(scale, scale, origin)
                }) {
                    drawImage(
                        image = snapshot,
                        dstSize = dstSize,
                        alpha = alpha,
                    )
                }
            }
        }
    }
}
