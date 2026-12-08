package com.pingx.nexchat.core.designsystem.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

/**
 * Vector Ping-X brand mark matching the approved Electric Blue Speech Bubble + Lightning "X" logo.
 */
@Composable
fun PingXLogoMark(
    modifier: Modifier = Modifier.size(64.dp),
    showSquircleBackground: Boolean = true
) {
    Canvas(modifier = modifier) {
        val sx = size.width / 108f
        val sy = size.height / 108f

        scale(scaleX = sx, scaleY = sy, pivot = Offset.Zero) {
            if (showSquircleBackground) {
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF0095FF),
                            Color(0xFF007AFF),
                            Color(0xFF0047AB)
                        ),
                        start = Offset(10f, 8f),
                        end = Offset(98f, 100f)
                    ),
                    topLeft = Offset(4f, 4f),
                    size = Size(100f, 100f),
                    cornerRadius = CornerRadius(24f, 24f)
                )
            }

            fun buildBubblePath(dx: Float = 0f, dy: Float = 0f): Path = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = 26f + dx,
                        top = 29f + dy,
                        right = 82f + dx,
                        bottom = 68f + dy,
                        cornerRadius = CornerRadius(10f, 10f)
                    )
                )
                // Bottom-left speech tail
                moveTo(34f + dx, 67f + dy)
                lineTo(34f + dx, 78.5f + dy)
                lineTo(48f + dx, 67f + dy)
                close()
            }

            // Soft elevation shadow
            drawPath(
                path = buildBubblePath(dx = 1.4f, dy = 2.4f),
                color = Color(0x36001E4D)
            )

            // Crisp white speech bubble
            drawPath(
                path = buildBubblePath(),
                color = Color.White
            )

            // Outer electric cyan dynamic Lightning-X
            val outerSpark = Path().apply {
                moveTo(38.5f, 65.5f)
                lineTo(48.2f, 49.0f)
                lineTo(40.5f, 38.0f)
                lineTo(54.5f, 41.8f)
                lineTo(69.5f, 32.0f)
                lineTo(59.8f, 49.0f)
                lineTo(67.5f, 60.0f)
                lineTo(53.5f, 56.2f)
                close()
            }
            drawPath(
                path = outerSpark,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF00F5D4), Color(0xFF00D9FF)),
                    start = Offset(40f, 32f),
                    end = Offset(68f, 65f)
                )
            )

            // Inner white hollow Lightning-X core
            val innerSpark = Path().apply {
                moveTo(43.8f, 59.8f)
                lineTo(51.0f, 49.0f)
                lineTo(45.2f, 41.8f)
                lineTo(54.3f, 44.5f)
                lineTo(64.2f, 37.8f)
                lineTo(57.0f, 49.0f)
                lineTo(62.8f, 56.2f)
                lineTo(53.7f, 53.5f)
                close()
            }
            drawPath(
                path = innerSpark,
                color = Color.White
            )
        }
    }
}
