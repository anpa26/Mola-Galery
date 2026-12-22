package id.mola.galery.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
fun GridIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        val gap = 2.5.dp.toPx()
        val side = (size.minDimension - gap) / 2f
        val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        listOf(
            Offset.Zero,
            Offset(side + gap, 0f),
            Offset(0f, side + gap),
            Offset(side + gap, side + gap)
        ).forEach { clipboardManager ->
            drawRoundRect(
                color = color,
                topLeft = clipboardManager,
                size = Size(side, side),
                cornerRadius = corner,
                style = Stroke(width = strokeWidth)
            )
        }
    }
}

@Composable
fun StackIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        val corner = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.22f, size.height * 0.08f),
            size = Size(size.width * 0.7f, size.height * 0.7f),
            cornerRadius = corner,
            style = Stroke(width = strokeWidth)
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.08f, size.height * 0.22f),
            size = Size(size.width * 0.7f, size.height * 0.7f),
            cornerRadius = corner,
            style = Stroke(width = strokeWidth)
        )
    }
}

@Composable
fun SearchIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.dp.toPx()
        drawCircle(
            color = color,
            radius = size.minDimension * 0.32f,
            center = Offset(size.width * 0.42f, size.height * 0.42f),
            style = Stroke(width = strokeWidth)
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.66f, size.height * 0.66f),
            end = Offset(size.width * 0.9f, size.height * 0.9f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun CheckIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.18f, size.height * 0.55f)
            lineTo(size.width * 0.42f, size.height * 0.78f)
            lineTo(size.width * 0.85f, size.height * 0.25f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun FilterIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.9.dp.toPx()
        listOf(0.28f to 0.36f, 0.5f to 0.26f, 0.72f to 0.16f).forEach { (y, half) ->
            drawLine(
                color,
                Offset(size.width * (0.5f - half), size.height * y),
                Offset(size.width * (0.5f + half), size.height * y),
                strokeWidth,
                StrokeCap.Round
            )
        }
    }
}

@Composable
fun EllipsisIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        listOf(0.24f, 0.5f, 0.76f).forEach { x ->
            drawCircle(color, size.minDimension * 0.075f, Offset(size.width * x, size.height / 2f))
        }
    }
}

@Composable
fun PersonIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawCircle(color, size.minDimension * 0.16f, Offset(size.width / 2f, size.height * 0.3f), style = Stroke(width = strokeWidth))
        drawArc(color, 180f, 180f, false, Offset(size.width * 0.22f, size.height * 0.5f), Size(size.width * 0.56f, size.height * 0.52f), style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
    }
}

@Composable
fun PencilIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        val body = Path().apply {
            moveTo(size.width * 0.16f, size.height * 0.84f)
            lineTo(size.width * 0.22f, size.height * 0.62f)
            lineTo(size.width * 0.68f, size.height * 0.16f)
            lineTo(size.width * 0.84f, size.height * 0.32f)
            lineTo(size.width * 0.38f, size.height * 0.78f)
            close()
        }
        drawPath(body, color, style = Stroke(width = strokeWidth, join = StrokeJoin.Round))
        drawLine(
            color,
            Offset(size.width * 0.60f, size.height * 0.24f),
            Offset(size.width * 0.76f, size.height * 0.40f),
            strokeWidth,
            StrokeCap.Round
        )
        drawLine(
            color,
            Offset(size.width * 0.22f, size.height * 0.62f),
            Offset(size.width * 0.38f, size.height * 0.78f),
            strokeWidth,
            StrokeCap.Round
        )
    }
}

@Composable
fun TakenByMeIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.2.dp.toPx()
        val w = size.width
        val h = size.height
        fun bracket(startX: Float, startY: Float, cornerX: Float, cornerY: Float, endX: Float, endY: Float) {
            val radius = 0.10f
            val beforeX = cornerX + (startX - cornerX).coerceIn(-radius, radius)
            val beforeY = cornerY + (startY - cornerY).coerceIn(-radius, radius)
            val afterX = cornerX + (endX - cornerX).coerceIn(-radius, radius)
            val afterY = cornerY + (endY - cornerY).coerceIn(-radius, radius)
            val path = Path().apply {
                moveTo(w * startX, h * startY)
                lineTo(w * beforeX, h * beforeY)
                quadraticTo(w * cornerX, h * cornerY, w * afterX, h * afterY)
                lineTo(w * endX, h * endY)
            }
            drawPath(path, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        }
        bracket(0.30f, 0.08f, 0.08f, 0.08f, 0.08f, 0.30f)
        bracket(0.70f, 0.08f, 0.92f, 0.08f, 0.92f, 0.30f)
        bracket(0.08f, 0.70f, 0.08f, 0.92f, 0.30f, 0.92f)
        bracket(0.92f, 0.70f, 0.92f, 0.92f, 0.70f, 0.92f)
        drawCircle(color, size.minDimension * 0.14f, Offset(w * 0.5f, h * 0.4f))
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(w * 0.22f, h * 0.52f),
            size = Size(w * 0.56f, h * 0.72f)
        )
    }
}

@Composable
fun VideoCameraIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.2.dp.toPx()
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.06f, h * 0.24f),
            size = Size(w * 0.56f, h * 0.52f),
            cornerRadius = CornerRadius(w * 0.12f, h * 0.12f),
            style = Stroke(width = strokeWidth)
        )
        val lens = Path().apply {
            moveTo(w * 0.62f, h * 0.42f)
            lineTo(w * 0.92f, h * 0.28f)
            lineTo(w * 0.92f, h * 0.72f)
            lineTo(w * 0.62f, h * 0.58f)
            close()
        }
        drawPath(lens, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun HeartIcon(color: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Canvas(modifier = modifier) {
        val unit = size.minDimension / 24f
        val sx = unit
        val sy = unit
        val path = Path().apply {
            moveTo(12f * sx, 21.35f * sy)
            lineTo(10.55f * sx, 20.03f * sy)
            cubicTo(5.4f * sx, 15.36f * sy, 2f * sx, 12.28f * sy, 2f * sx, 8.5f * sy)
            cubicTo(2f * sx, 5.42f * sy, 4.42f * sx, 3f * sy, 7.5f * sx, 3f * sy)
            cubicTo(9.24f * sx, 3f * sy, 10.91f * sx, 3.81f * sy, 12f * sx, 5.09f * sy)
            cubicTo(13.09f * sx, 3.81f * sy, 14.76f * sx, 3f * sy, 16.5f * sx, 3f * sy)
            cubicTo(19.58f * sx, 3f * sy, 22f * sx, 5.42f * sy, 22f * sx, 8.5f * sy)
            cubicTo(22f * sx, 12.28f * sy, 18.6f * sx, 15.36f * sy, 13.45f * sx, 20.04f * sy)
            lineTo(12f * sx, 21.35f * sy)
            close()
        }
        if (filled) {
            drawPath(path, color)
        } else {
            drawPath(path, color, style = Stroke(width = 1.8.dp.toPx()))
        }
    }
}

@Composable
fun StarIcon(color: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Canvas(modifier = modifier) {
        val unit = size.minDimension / 24f
        val path = Path().apply {
            moveTo(12f * unit, 2f * unit)
            lineTo(15.09f * unit, 8.26f * unit)
            lineTo(22f * unit, 9.27f * unit)
            lineTo(17f * unit, 14.14f * unit)
            lineTo(18.18f * unit, 21.02f * unit)
            lineTo(12f * unit, 17.77f * unit)
            lineTo(5.82f * unit, 21.02f * unit)
            lineTo(7f * unit, 14.14f * unit)
            lineTo(2f * unit, 9.27f * unit)
            lineTo(8.91f * unit, 8.26f * unit)
            close()
        }
        if (filled) {
            drawPath(path, color)
        } else {
            drawPath(
                path,
                color,
                style = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
fun ShareIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawLine(color, Offset(size.width / 2f, size.height * 0.12f), Offset(size.width / 2f, size.height * 0.58f), strokeWidth, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.34f, size.height * 0.28f), Offset(size.width / 2f, size.height * 0.12f), strokeWidth, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.66f, size.height * 0.28f), Offset(size.width / 2f, size.height * 0.12f), strokeWidth, StrokeCap.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.2f, size.height * 0.42f),
            size = Size(size.width * 0.6f, size.height * 0.46f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(width = strokeWidth)
        )
    }
}

@Composable
fun TrashIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawLine(color, Offset(size.width * 0.18f, size.height * 0.28f), Offset(size.width * 0.82f, size.height * 0.28f), strokeWidth, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.4f, size.height * 0.28f), Offset(size.width * 0.42f, size.height * 0.16f), strokeWidth, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.6f, size.height * 0.28f), Offset(size.width * 0.58f, size.height * 0.16f), strokeWidth, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.42f, size.height * 0.16f), Offset(size.width * 0.58f, size.height * 0.16f), strokeWidth, StrokeCap.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.26f, size.height * 0.32f),
            size = Size(size.width * 0.48f, size.height * 0.56f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(width = strokeWidth)
        )
        drawLine(color, Offset(size.width * 0.42f, size.height * 0.46f), Offset(size.width * 0.42f, size.height * 0.74f), strokeWidth, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.58f, size.height * 0.46f), Offset(size.width * 0.58f, size.height * 0.74f), strokeWidth, StrokeCap.Round)
    }
}

@Composable
fun InfoIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawCircle(color, size.minDimension * 0.42f, center, style = Stroke(width = 1.8.dp.toPx()))
        drawCircle(color, size.minDimension * 0.055f, Offset(size.width / 2f, size.height * 0.32f))
        drawLine(
            color,
            Offset(size.width / 2f, size.height * 0.46f),
            Offset(size.width / 2f, size.height * 0.72f),
            2.dp.toPx(),
            StrokeCap.Round
        )
    }
}

@Composable
fun WarningIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        val path = Path().apply {
            moveTo(size.width / 2f, size.height * 0.14f)
            lineTo(size.width * 0.88f, size.height * 0.82f)
            lineTo(size.width * 0.12f, size.height * 0.82f)
            close()
        }
        drawPath(path, color, style = Stroke(width = strokeWidth, join = StrokeJoin.Round))
        drawLine(
            color,
            Offset(size.width / 2f, size.height * 0.42f),
            Offset(size.width / 2f, size.height * 0.62f),
            2.dp.toPx(),
            StrokeCap.Round
        )
        drawCircle(color, size.minDimension * 0.045f, Offset(size.width / 2f, size.height * 0.72f))
    }
}

@Composable
fun SlidersIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.7.dp.toPx()
        listOf(0.3f to 0.62f, 0.5f to 0.38f, 0.7f to 0.7f).forEach { (y, x) ->
            drawLine(color, Offset(size.width * 0.16f, size.height * y), Offset(size.width * 0.84f, size.height * y), strokeWidth, StrokeCap.Round)
            drawCircle(color, size.minDimension * 0.1f, Offset(size.width * x, size.height * y), style = Stroke(width = strokeWidth))
        }
    }
}

@Composable
fun CloseIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.dp.toPx()
        drawLine(color, Offset(size.width * 0.28f, size.height * 0.28f), Offset(size.width * 0.72f, size.height * 0.72f), strokeWidth, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.72f, size.height * 0.28f), Offset(size.width * 0.28f, size.height * 0.72f), strokeWidth, StrokeCap.Round)
    }
}

@Composable
fun LibraryIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val corner = CornerRadius(size.minDimension * 0.075f, size.minDimension * 0.075f)
        fun roundedRect(left: Float, top: Float, right: Float, bottom: Float) = Path().apply {
            addRoundRect(RoundRect(left * w, top * h, right * w, bottom * h, corner))
        }
        val back = roundedRect(0.075f, 0.115f, 0.675f, 0.715f)
        val gap = roundedRect(0.24f, 0.265f, 0.95f, 0.93f)
        val front = roundedRect(0.28f, 0.305f, 0.915f, 0.895f)
        val sun = Path().apply {
            addOval(
                androidx.compose.ui.geometry.Rect(
                    center = Offset(w * 0.505f, h * 0.51f),
                    radius = size.minDimension * 0.058f
                )
            )
        }
        val mountain = Path().apply {
            moveTo(w * 0.28f, h * 0.82f)
            lineTo(w * 0.49f, h * 0.625f)
            lineTo(w * 0.59f, h * 0.73f)
            lineTo(w * 0.695f, h * 0.655f)
            lineTo(w * 0.915f, h * 0.835f)
            lineTo(w * 0.915f, h * 0.895f)
            lineTo(w * 0.28f, h * 0.895f)
            close()
        }
        val icon = Path().apply {
            op(back, gap, PathOperation.Difference)
            op(this, front, PathOperation.Union)
            op(this, sun, PathOperation.Difference)
            op(this, mountain, PathOperation.Difference)
        }
        drawPath(icon, color)
    }
}

@Composable
fun CollectionsIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawCollectionsIcon(color)
    }
}

@Composable
fun NotInAlbumIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawCollectionsIcon(color)
        drawLine(
            color = color,
            start = Offset(size.width * 0.08f, size.height * 0.08f),
            end = Offset(size.width * 0.92f, size.height * 0.92f),
            strokeWidth = 1.9.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawCollectionsIcon(color: Color) {
        val scale = size.minDimension / 56f
        val offsetX = (size.width - 56f * scale) / 2f
        val offsetY = (size.height - 56f * scale) / 2f
        fun x(value: Float) = offsetX + value * scale
        fun y(value: Float) = offsetY + value * scale
        val path = Path().apply {
            fillType = PathFillType.EvenOdd
            moveTo(x(12.6952f), y(4.6562f))
            lineTo(x(43.3280f), y(4.6562f))
            cubicTo(x(43.1874f), y(2.6875f), x(42.0624f), y(1.6328f), x(39.9062f), y(1.6328f))
            lineTo(x(16.1171f), y(1.6328f))
            cubicTo(x(13.9609f), y(1.6328f), x(12.8358f), y(2.6875f), x(12.6952f), y(4.6562f))
            close()
            moveTo(x(8.1015f), y(11.1484f))
            lineTo(x(47.9454f), y(11.1484f))
            cubicTo(x(47.5936f), y(9.0156f), x(46.5625f), y(7.8438f), x(44.2187f), y(7.8438f))
            lineTo(x(11.8046f), y(7.8438f))
            cubicTo(x(9.4609f), y(7.8438f), x(8.4531f), y(9.0156f), x(8.1015f), y(11.1484f))
            close()
            moveTo(x(10.2343f), y(54.3672f))
            lineTo(x(45.7888f), y(54.3672f))
            cubicTo(x(50.6641f), y(54.3672f), x(53.1251f), y(51.9297f), x(53.1251f), y(47.1016f))
            lineTo(x(53.1251f), y(22.2109f))
            cubicTo(x(53.1251f), y(17.3828f), x(50.6641f), y(14.9453f), x(45.7888f), y(14.9453f))
            lineTo(x(10.2343f), y(14.9453f))
            cubicTo(x(5.3358f), y(14.9453f), x(2.8749f), y(17.3594f), x(2.8749f), y(22.2109f))
            lineTo(x(2.8749f), y(47.1016f))
            cubicTo(x(2.8749f), y(51.9297f), x(5.3358f), y(54.3672f), x(10.2343f), y(54.3672f))
            close()
            moveTo(x(10.3046f), y(50.5938f))
            cubicTo(x(7.9609f), y(50.5938f), x(6.6484f), y(49.3281f), x(6.6484f), y(46.8906f))
            lineTo(x(6.6484f), y(22.3984f))
            cubicTo(x(6.6484f), y(19.9609f), x(7.9609f), y(18.7187f), x(10.3046f), y(18.7187f))
            lineTo(x(45.7187f), y(18.7187f))
            cubicTo(x(48.0390f), y(18.7187f), x(49.3513f), y(19.9609f), x(49.3513f), y(22.3984f))
            lineTo(x(49.3513f), y(46.8906f))
            cubicTo(x(49.3513f), y(49.3281f), x(48.0390f), y(50.5938f), x(45.7187f), y(50.5938f))
            close()
        }
        drawPath(path, color)
}

@Composable
fun PlayIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.30f, size.height * 0.18f)
            lineTo(size.width * 0.76f, size.height * 0.5f)
            lineTo(size.width * 0.30f, size.height * 0.82f)
            close()
        }
        drawPath(path, color)
    }
}

@Composable
fun PauseIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRoundRect(
            color,
            topLeft = Offset(size.width * 0.26f, size.height * 0.18f),
            size = Size(size.width * 0.17f, size.height * 0.64f),
            cornerRadius = CornerRadius(size.width * 0.05f, size.width * 0.05f)
        )
        drawRoundRect(
            color,
            topLeft = Offset(size.width * 0.57f, size.height * 0.18f),
            size = Size(size.width * 0.17f, size.height * 0.64f),
            cornerRadius = CornerRadius(size.width * 0.05f, size.width * 0.05f)
        )
    }
}

@Composable
fun BackIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.4.dp.toPx()
        drawLine(
            color,
            Offset(size.width * 0.62f, size.height * 0.16f),
            Offset(size.width * 0.34f, size.height * 0.5f),
            strokeWidth,
            StrokeCap.Round
        )
        drawLine(
            color,
            Offset(size.width * 0.34f, size.height * 0.5f),
            Offset(size.width * 0.62f, size.height * 0.84f),
            strokeWidth,
            StrokeCap.Round
        )
    }
}

@Composable
fun ChevronIcon(color: Color, modifier: Modifier = Modifier, down: Boolean = false, up: Boolean = false) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.4.dp.toPx()
        if (up) {
            drawLine(color, Offset(size.width * 0.16f, size.height * 0.62f), Offset(size.width * 0.5f, size.height * 0.34f), strokeWidth, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.5f, size.height * 0.34f), Offset(size.width * 0.84f, size.height * 0.62f), strokeWidth, StrokeCap.Round)
        } else if (down) {
            drawLine(color, Offset(size.width * 0.16f, size.height * 0.38f), Offset(size.width * 0.5f, size.height * 0.66f), strokeWidth, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.84f, size.height * 0.38f), Offset(size.width * 0.5f, size.height * 0.66f), strokeWidth, StrokeCap.Round)
        } else {
            drawLine(color, Offset(size.width * 0.38f, size.height * 0.22f), Offset(size.width * 0.64f, size.height * 0.5f), strokeWidth, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.64f, size.height * 0.5f), Offset(size.width * 0.38f, size.height * 0.78f), strokeWidth, StrokeCap.Round)
        }
    }
}

@Composable
fun ClockIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawCircle(color, size.minDimension * 0.42f, center, style = Stroke(width = 1.8.dp.toPx()))
        drawLine(color, center, Offset(size.width / 2f, size.height * 0.3f), 1.8.dp.toPx(), StrokeCap.Round)
        drawLine(color, center, Offset(size.width * 0.66f, size.height * 0.58f), 1.8.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun EyeOffIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.7.dp.toPx()
        drawPath(Path().apply {
            moveTo(size.width * 0.08f, size.height * 0.5f)
            cubicTo(size.width * 0.28f, size.height * 0.24f, size.width * 0.72f, size.height * 0.24f, size.width * 0.92f, size.height * 0.5f)
            cubicTo(size.width * 0.72f, size.height * 0.76f, size.width * 0.28f, size.height * 0.76f, size.width * 0.08f, size.height * 0.5f)
            close()
        }, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        drawCircle(color, size.minDimension * 0.12f, center, style = Stroke(width = strokeWidth))
        drawLine(color, Offset(size.width * 0.14f, size.height * 0.14f), Offset(size.width * 0.86f, size.height * 0.86f), strokeWidth, StrokeCap.Round)
    }
}

@Composable
fun MapIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        val path = Path().apply {
            moveTo(size.width / 2f, size.height * 0.9f)
            cubicTo(size.width * 0.2f, size.height * 0.62f, size.width * 0.16f, size.height * 0.46f, size.width * 0.16f, size.height * 0.36f)
            cubicTo(size.width * 0.16f, size.height * 0.18f, size.width * 0.31f, size.height * 0.1f, size.width / 2f, size.height * 0.1f)
            cubicTo(size.width * 0.69f, size.height * 0.1f, size.width * 0.84f, size.height * 0.18f, size.width * 0.84f, size.height * 0.36f)
            cubicTo(size.width * 0.84f, size.height * 0.46f, size.width * 0.8f, size.height * 0.62f, size.width / 2f, size.height * 0.9f)
            close()
        }
        drawPath(path, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        drawCircle(color, size.minDimension * 0.11f, Offset(size.width / 2f, size.height * 0.36f), style = Stroke(width = strokeWidth))
    }
}

@Composable
fun CopyIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.7.dp.toPx()
        drawRoundRect(color, Offset(size.width * 0.34f, size.height * 0.34f), Size(size.width * 0.52f, size.height * 0.56f), CornerRadius(3.dp.toPx(), 3.dp.toPx()), style = Stroke(width = strokeWidth))
        drawRoundRect(color, Offset(size.width * 0.14f, size.height * 0.14f), Size(size.width * 0.52f, size.height * 0.56f), CornerRadius(3.dp.toPx(), 3.dp.toPx()), style = Stroke(width = strokeWidth))
    }
}

@Composable
fun QrCodeIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.7.dp.toPx()
        val cell = size.minDimension / 7f
        fun finder(x: Float, y: Float) {
            drawRoundRect(color, Offset(x, y), Size(cell * 3f, cell * 3f), CornerRadius(2.dp.toPx(), 2.dp.toPx()), style = Stroke(width = strokeWidth))
            drawRect(color, Offset(x + cell, y + cell), Size(cell, cell))
        }
        finder(0f, 0f)
        finder(size.width - cell * 3f, 0f)
        finder(0f, size.height - cell * 3f)
        drawRect(color, Offset(cell * 4f, cell * 4f), Size(cell, cell))
        drawRect(color, Offset(cell * 6f, cell * 4f), Size(cell, cell))
        drawRect(color, Offset(cell * 5f, cell * 5f), Size(cell, cell))
        drawRect(color, Offset(cell * 4f, cell * 6f), Size(cell, cell))
        drawRect(color, Offset(cell * 6f, cell * 6f), Size(cell, cell))
    }
}

@Composable
fun LockIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRoundRect(color, Offset(size.width * 0.22f, size.height * 0.44f), Size(size.width * 0.56f, size.height * 0.42f), CornerRadius(3.dp.toPx(), 3.dp.toPx()))
        drawArc(color, 180f, 180f, false, Offset(size.width * 0.32f, size.height * 0.14f), Size(size.width * 0.36f, size.height * 0.4f), style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
fun FlipIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        var y = size.height * 0.12f
        while (y < size.height * 0.84f) {
            drawLine(color, Offset(size.width / 2f, y), Offset(size.width / 2f, y + size.height * 0.08f), strokeWidth, StrokeCap.Round)
            y += size.height * 0.17f
        }
        drawPath(Path().apply {
            moveTo(size.width * 0.4f, size.height * 0.26f)
            lineTo(size.width * 0.12f, size.height * 0.5f)
            lineTo(size.width * 0.4f, size.height * 0.74f)
            close()
        }, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        drawPath(Path().apply {
            moveTo(size.width * 0.6f, size.height * 0.26f)
            lineTo(size.width * 0.88f, size.height * 0.5f)
            lineTo(size.width * 0.6f, size.height * 0.74f)
            close()
        }, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
    }
}

@Composable
fun RotateIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawRoundRect(color, Offset(size.width * 0.22f, size.height * 0.34f), Size(size.width * 0.52f, size.height * 0.52f), CornerRadius(2.4.dp.toPx(), 2.4.dp.toPx()), style = Stroke(width = strokeWidth))
        drawArc(color, -90f, 110f, false, Offset(size.width * 0.14f, size.height * 0.08f), Size(size.width * 0.72f, size.height * 0.72f), style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        drawPath(Path().apply {
            moveTo(size.width * 0.5f, size.height * 0.02f)
            lineTo(size.width * 0.36f, size.height * 0.12f)
            lineTo(size.width * 0.52f, size.height * 0.2f)
        }, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
    }
}

@Composable
fun AspectIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawRoundRect(color, Offset(size.width * 0.08f, size.height * 0.22f), Size(size.width * 0.84f, size.height * 0.56f), CornerRadius(2.dp.toPx(), 2.dp.toPx()), style = Stroke(width = strokeWidth))
        drawLine(color, Offset(size.width * 0.08f, size.height * 0.5f), Offset(size.width * 0.92f, size.height * 0.5f), strokeWidth * 0.7f)
        drawLine(color, Offset(size.width * 0.5f, size.height * 0.22f), Offset(size.width * 0.5f, size.height * 0.78f), strokeWidth * 0.7f)
    }
}

@Composable
fun DialIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        val cx = size.width / 2f
        val cy = size.height * 0.62f
        drawArc(color, 180f, 180f, false, Offset(size.width * 0.16f, size.height * 0.28f), Size(size.width * 0.68f, size.height * 0.68f), style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        listOf(-60f, -30f, 0f, 30f, 60f).forEach { deg ->
            val rad = Math.toRadians((deg - 90f).toDouble())
            val r1 = size.minDimension * 0.26f
            val r2 = size.minDimension * 0.33f
            drawLine(color, Offset(cx + (kotlin.math.cos(rad) * r1).toFloat(), cy + (kotlin.math.sin(rad) * r1).toFloat()), Offset(cx + (kotlin.math.cos(rad) * r2).toFloat(), cy + (kotlin.math.sin(rad) * r2).toFloat()), strokeWidth, StrokeCap.Round)
        }
        drawLine(color, Offset(cx, cy), Offset(size.width * 0.66f, size.height * 0.38f), strokeWidth, StrokeCap.Round)
        drawCircle(color, size.minDimension * 0.05f, Offset(cx, cy))
        drawLine(color, Offset(size.width * 0.14f, size.height * 0.86f), Offset(size.width * 0.86f, size.height * 0.86f), strokeWidth, StrokeCap.Round)
    }
}

@Composable
fun FilterCirclesIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawCircle(color, size.minDimension * 0.28f, Offset(size.width * 0.38f, size.height / 2f), style = Stroke(width = strokeWidth))
        drawCircle(color, size.minDimension * 0.28f, Offset(size.width * 0.62f, size.height / 2f), style = Stroke(width = strokeWidth))
    }
}

@Composable
fun CropIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.9.dp.toPx()
        drawPath(Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.1f)
            lineTo(size.width * 0.28f, size.height * 0.66f)
            quadraticBezierTo(size.width * 0.28f, size.height * 0.74f, size.width * 0.36f, size.height * 0.74f)
            lineTo(size.width * 0.92f, size.height * 0.74f)
        }, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        drawPath(Path().apply {
            moveTo(size.width * 0.72f, size.height * 0.9f)
            lineTo(size.width * 0.72f, size.height * 0.34f)
            quadraticBezierTo(size.width * 0.72f, size.height * 0.26f, size.width * 0.64f, size.height * 0.26f)
            lineTo(size.width * 0.08f, size.height * 0.26f)
        }, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
    }
}

@Composable
fun TrimIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawCircle(
            color, size.minDimension * 0.14f,
            Offset(size.width * 0.24f, size.height * 0.24f),
            style = Stroke(width = strokeWidth)
        )
        drawCircle(
            color, size.minDimension * 0.14f,
            Offset(size.width * 0.24f, size.height * 0.76f),
            style = Stroke(width = strokeWidth)
        )
        drawLine(
            color,
            Offset(size.width * 0.34f, size.height * 0.32f),
            Offset(size.width * 0.88f, size.height * 0.82f),
            strokeWidth, StrokeCap.Round
        )
        drawLine(
            color,
            Offset(size.width * 0.34f, size.height * 0.68f),
            Offset(size.width * 0.88f, size.height * 0.18f),
            strokeWidth, StrokeCap.Round
        )
    }
}

@Composable
fun AxisStraightenIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawPath(Path().apply {
            moveTo(size.width * 0.18f, size.height * 0.34f)
            lineTo(size.width * 0.82f, size.height * 0.22f)
            lineTo(size.width * 0.82f, size.height * 0.66f)
            lineTo(size.width * 0.18f, size.height * 0.78f)
            close()
        }, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        drawLine(color, Offset(size.width * 0.08f, size.height * 0.88f), Offset(size.width * 0.92f, size.height * 0.88f), strokeWidth, StrokeCap.Round)
    }
}

@Composable
fun AxisVerticalIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawPath(Path().apply {
            moveTo(size.width * 0.32f, size.height * 0.14f)
            lineTo(size.width * 0.68f, size.height * 0.14f)
            lineTo(size.width * 0.84f, size.height * 0.86f)
            lineTo(size.width * 0.16f, size.height * 0.86f)
            close()
        }, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        var y = size.height * 0.24f
        while (y < size.height * 0.8f) {
            drawLine(color, Offset(size.width / 2f, y), Offset(size.width / 2f, y + size.height * 0.07f), strokeWidth, StrokeCap.Round)
            y += size.height * 0.15f
        }
    }
}

@Composable
fun AxisHorizontalIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawPath(Path().apply {
            moveTo(size.width * 0.14f, size.height * 0.32f)
            lineTo(size.width * 0.86f, size.height * 0.16f)
            lineTo(size.width * 0.86f, size.height * 0.84f)
            lineTo(size.width * 0.14f, size.height * 0.68f)
            close()
        }, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        var x = size.width * 0.24f
        while (x < size.width * 0.8f) {
            drawLine(color, Offset(x, size.height / 2f), Offset(x + size.width * 0.07f, size.height / 2f), strokeWidth, StrokeCap.Round)
            x += size.width * 0.15f
        }
    }
}

@Composable
fun SunIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawCircle(color, size.minDimension * 0.2f, center, style = Stroke(width = strokeWidth))
        for (i in 0 until 8) {
            val angle = i * Math.PI / 4
            val inner = size.minDimension * 0.32f
            val outer = size.minDimension * 0.44f
            drawLine(
                color,
                Offset(center.x + (inner * kotlin.math.cos(angle)).toFloat(), center.y + (inner * kotlin.math.sin(angle)).toFloat()),
                Offset(center.x + (outer * kotlin.math.cos(angle)).toFloat(), center.y + (outer * kotlin.math.sin(angle)).toFloat()),
                strokeWidth, StrokeCap.Round
            )
        }
    }
}

@Composable
fun MoonIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.72f, size.height * 0.1f)
            cubicTo(size.width * 0.42f, size.height * 0.2f, size.width * 0.26f, size.height * 0.42f, size.width * 0.26f, size.height * 0.58f)
            cubicTo(size.width * 0.26f, size.height * 0.8f, size.width * 0.44f, size.height * 0.92f, size.width * 0.68f, size.height * 0.92f)
            cubicTo(size.width * 0.5f, size.height * 0.78f, size.width * 0.42f, size.height * 0.64f, size.width * 0.42f, size.height * 0.48f)
            cubicTo(size.width * 0.42f, size.height * 0.3f, size.width * 0.54f, size.height * 0.16f, size.width * 0.72f, size.height * 0.1f)
            close()
        }
        drawPath(path, color, style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun SpeakerIcon(color: Color, muted: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        val path = Path().apply {
            moveTo(size.width * 0.12f, size.height * 0.38f)
            lineTo(size.width * 0.30f, size.height * 0.38f)
            lineTo(size.width * 0.52f, size.height * 0.20f)
            lineTo(size.width * 0.52f, size.height * 0.80f)
            lineTo(size.width * 0.30f, size.height * 0.62f)
            lineTo(size.width * 0.12f, size.height * 0.62f)
            close()
        }
        drawPath(path, color)
        if (muted) {
            drawLine(color, Offset(size.width * 0.62f, size.height * 0.36f), Offset(size.width * 0.88f, size.height * 0.64f), strokeWidth, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.88f, size.height * 0.36f), Offset(size.width * 0.62f, size.height * 0.64f), strokeWidth, StrokeCap.Round)
        } else {
            drawArc(color, -55f, 110f, false, Offset(size.width * 0.48f, size.height * 0.30f), Size(size.width * 0.34f, size.height * 0.40f), style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
            drawArc(color, -55f, 110f, false, Offset(size.width * 0.48f, size.height * 0.18f), Size(size.width * 0.50f, size.height * 0.64f), style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        }
    }
}

@Composable
fun TextIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        val left = size.width * 0.16f
        val widths = listOf(0.68f, 0.68f, 0.46f)
        widths.forEachIndexed { index, fraction ->
            val y = size.height * (0.28f + index * 0.22f)
            drawLine(
                color = color,
                start = Offset(left, y),
                end = Offset(left + size.width * fraction, y),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun AdjustToolIcon(index: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val w = size.width
        val h = size.height
        when (index) {
            0 -> {
                drawCircle(color, w * 0.18f, center, style = Stroke(stroke))
                for (i in 0 until 8) {
                    val a = i * Math.PI / 4
                    drawLine(color, Offset(center.x + (w * 0.30f * kotlin.math.cos(a)).toFloat(), center.y + (h * 0.30f * kotlin.math.sin(a)).toFloat()), Offset(center.x + (w * 0.44f * kotlin.math.cos(a)).toFloat(), center.y + (h * 0.44f * kotlin.math.sin(a)).toFloat()), stroke, StrokeCap.Round)
                }
            }
            1 -> {
                drawCircle(color, w * 0.36f, center, style = Stroke(stroke))
                drawArc(color, -90f, 180f, true, Offset(w * 0.14f, h * 0.14f), Size(w * 0.72f, h * 0.72f))
            }
            2, 7 -> {
                val path = Path().apply {
                    moveTo(w * 0.5f, h * 0.08f)
                    cubicTo(w * 0.72f, h * 0.38f, w * 0.86f, h * 0.55f, w * 0.86f, h * 0.70f)
                    cubicTo(w * 0.86f, h * 0.88f, w * 0.70f, h * 0.96f, w * 0.5f, h * 0.96f)
                    cubicTo(w * 0.30f, h * 0.96f, w * 0.14f, h * 0.88f, w * 0.14f, h * 0.70f)
                    cubicTo(w * 0.14f, h * 0.55f, w * 0.28f, h * 0.38f, w * 0.5f, h * 0.08f)
                    close()
                }
                drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (index == 7) drawCircle(color, w * 0.10f, Offset(w * 0.5f, h * 0.70f))
            }
            3 -> {
                drawCircle(color, w * 0.40f, center, style = Stroke(stroke))
                drawCircle(color, w * 0.16f, center, style = Stroke(stroke))
                for (i in 0 until 6) {
                    val a = i * Math.PI / 3
                    drawLine(color, Offset(center.x + (w * 0.16f * kotlin.math.cos(a)).toFloat(), center.y + (h * 0.16f * kotlin.math.sin(a)).toFloat()), Offset(center.x + (w * 0.40f * kotlin.math.cos(a + 0.6)).toFloat(), center.y + (h * 0.40f * kotlin.math.sin(a + 0.6)).toFloat()), stroke, StrokeCap.Round)
                }
            }
            4 -> {
                drawArc(color, 180f, 180f, false, Offset(w * 0.18f, h * 0.18f), Size(w * 0.64f, h * 0.64f), style = Stroke(stroke, cap = StrokeCap.Round))
                drawLine(color, Offset(w * 0.08f, h * 0.72f), Offset(w * 0.92f, h * 0.72f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.5f, h * 0.06f), Offset(w * 0.5f, h * 0.20f), stroke, StrokeCap.Round)
            }
            5 -> {
                val path = Path().apply {
                    moveTo(w * 0.70f, h * 0.10f)
                    cubicTo(w * 0.42f, h * 0.20f, w * 0.26f, h * 0.42f, w * 0.26f, h * 0.58f)
                    cubicTo(w * 0.26f, h * 0.80f, w * 0.44f, h * 0.92f, w * 0.68f, h * 0.92f)
                    cubicTo(w * 0.50f, h * 0.78f, w * 0.42f, h * 0.64f, w * 0.42f, h * 0.48f)
                    cubicTo(w * 0.42f, h * 0.30f, w * 0.54f, h * 0.16f, w * 0.70f, h * 0.10f)
                    close()
                }
                drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            6 -> {
                drawLine(color, Offset(w * 0.5f, h * 0.10f), Offset(w * 0.5f, h * 0.68f), stroke * 1.6f, StrokeCap.Round)
                drawCircle(color, w * 0.20f, Offset(w * 0.5f, h * 0.78f), style = Stroke(stroke))
                drawCircle(color, w * 0.09f, Offset(w * 0.5f, h * 0.78f))
            }
            8 -> {
                val path = Path().apply {
                    moveTo(w * 0.5f, h * 0.06f); lineTo(w * 0.88f, h * 0.50f); lineTo(w * 0.5f, h * 0.94f); lineTo(w * 0.12f, h * 0.50f); close()
                }
                drawPath(path, color, style = Stroke(stroke, join = StrokeJoin.Round))
                drawLine(color, Offset(w * 0.5f, h * 0.06f), Offset(w * 0.5f, h * 0.94f), stroke, StrokeCap.Round)
            }
            9 -> {
                drawCircle(color, w * 0.42f, center, style = Stroke(stroke * 1.8f))
                drawCircle(color, w * 0.18f, center, style = Stroke(stroke))
            }
            else -> {
                drawCircle(color, w * 0.20f, Offset(w * 0.34f, h * 0.38f), style = Stroke(stroke))
                drawCircle(color, w * 0.14f, Offset(w * 0.68f, h * 0.30f), style = Stroke(stroke))
                drawCircle(color, w * 0.16f, Offset(w * 0.62f, h * 0.68f), style = Stroke(stroke))
                drawCircle(color, w * 0.09f, Offset(w * 0.30f, h * 0.74f))
            }
        }
    }
}

@Composable
fun SparklesIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        fun sparkle(cx: Float, cy: Float, r: Float) {
            drawPath(Path().apply {
                moveTo(cx, cy - r)
                quadraticBezierTo(cx, cy, cx + r, cy)
                quadraticBezierTo(cx, cy, cx, cy + r)
                quadraticBezierTo(cx, cy, cx - r, cy)
                quadraticBezierTo(cx, cy, cx, cy - r)
                close()
            }, color)
        }
        sparkle(size.width * 0.42f, size.height * 0.48f, size.minDimension * 0.34f)
        sparkle(size.width * 0.78f, size.height * 0.24f, size.minDimension * 0.16f)
        sparkle(size.width * 0.76f, size.height * 0.78f, size.minDimension * 0.13f)
    }
}

@Composable
fun CompareIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.8.dp.toPx()
        drawRoundRect(color, Offset(size.width * 0.1f, size.height * 0.14f), Size(size.width * 0.8f, size.height * 0.72f), CornerRadius(3.dp.toPx(), 3.dp.toPx()), style = Stroke(width = strokeWidth))
        drawRect(color, Offset(size.width * 0.1f, size.height * 0.14f), Size(size.width * 0.4f, size.height * 0.72f))
        drawLine(color, Offset(size.width * 0.5f, size.height * 0.14f), Offset(size.width * 0.5f, size.height * 0.86f), strokeWidth)
    }
}
