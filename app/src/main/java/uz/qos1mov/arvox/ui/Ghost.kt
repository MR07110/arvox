package uz.qos1mov.arvox.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import kotlinx.coroutines.launch

private const val BODY =
    "M35,45 C35,33.5 42.5,27 54,27 C65.5,27 73,33.5 73,45 L73,78.5 C73,81.6 69.6,82.6 67.7,80.4 " +
        "L65.4,77.8 C64.2,76.4 62.3,76.4 61.1,77.8 L56.2,83.2 C55,84.6 53,84.6 51.8,83.2 L46.9,77.8 " +
        "C45.7,76.4 43.8,76.4 42.6,77.8 L40.3,80.4 C38.4,82.6 35,81.6 35,78.5 Z"
private const val FACE =
    "M40,46 C40,37.5 45.5,32.5 54,32.5 C62.5,32.5 68,37.5 68,46 L68,64 C68,67 66,69 63,69 L45,69 C42,69 40,67 40,64 Z"

/** Shakllar chizilgan maydonning chap-yuqori burchagi. */
private const val LEFT = 32f
private const val TOP = 23f

/** Arvoh: suzadi, atrofga qaraydi, ko'z qisadi; [asleep] bo'lsa uxlaydi. Bosilsa sakraydi. */
@Composable
fun Ghost(
    modifier: Modifier = Modifier,
    body: Color = Ink,
    face: Color = Lime,
    eyes: Color = Ink,
    asleep: Boolean = false,
    onPoke: (() -> Unit)? = null,
) {
    val life = rememberInfiniteTransition(label = "ghost")
    val float by life.animateFloat(
        -1f,
        1f,
        infiniteRepeatable(tween(if (asleep) 2800 else 1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "float",
    )
    val open by life.animateFloat(
        1f,
        1f,
        infiniteRepeatable(
            keyframes {
                durationMillis = 4200
                1f at 3600
                0.08f at 3720
                1f at 3860
            },
        ),
        label = "blink",
    )
    val look by life.animateFloat(
        0f,
        0f,
        infiniteRepeatable(
            keyframes {
                durationMillis = 7000
                0f at 1500
                3f at 1800
                3f at 3000
                -3f at 3400
                -3f at 4900
                0f at 5200
            },
        ),
        label = "look",
    )
    val jump = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val poke = if (onPoke == null) {
        Modifier
    } else {
        Modifier.clickable(remember { MutableInteractionSource() }, indication = null) {
            onPoke()
            scope.launch {
                jump.animateTo(1f, tween(110))
                jump.animateTo(0f, spring(dampingRatio = 0.22f, stiffness = 260f))
            }
        }
    }
    Spacer(
        modifier
            .aspectRatio(44f / 64f)
            .graphicsLayer {
                translationY = float * size.height * 0.022f - jump.value * size.height * 0.16f
                rotationZ = float * 1.6f + jump.value * 9f
                scaleY = 1f + jump.value * 0.09f
            }
            .then(poke)
            .drawWithCache {
                // Shakl oldindan haqiqiy o'lchamga keltiriladi: Android 7 kattalashtirilgan shaklni xira chizadi.
                val unit = size.width / 44f
                val fit = Matrix().apply {
                    scale(unit, unit)
                    translate(-LEFT, -TOP)
                }
                fun shape(data: String) = PathParser().parsePathString(data).toPath().apply { transform(fit) }
                val bodyPath = shape(BODY)
                val facePath = shape(FACE)
                fun at(x: Float, y: Float) = Offset((x - LEFT) * unit, (y - TOP) * unit)
                onDrawBehind {
                    drawPath(bodyPath, body)
                    drawPath(facePath, face)
                    for ((x, tilt) in listOf(45.6f to -8f, 57f to 8f)) {
                        if (asleep) {
                            drawRoundRect(eyes, at(x - 0.6f, 52f), Size(6.6f * unit, 1.8f * unit), CornerRadius(unit))
                        } else {
                            val h = 11f * open * (1f + jump.value.coerceAtLeast(0f) * 0.5f)
                            rotate(tilt, at(x + 2.7f + look, 50.5f)) {
                                drawRoundRect(eyes, at(x + look, 50.5f - h / 2), Size(5.4f * unit, h * unit), CornerRadius(2.7f * unit))
                            }
                        }
                    }
                }
            },
    )
}
