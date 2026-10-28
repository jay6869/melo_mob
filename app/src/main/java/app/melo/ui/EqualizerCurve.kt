package app.melo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.melo.data.AudioSettings
import kotlin.math.roundToInt

/** A direct manipulation preview; ordinary accessible sliders remain below the curve. */
@Composable
internal fun EqualizerCurve(bands: List<Int>, onCommit: (Int, Int) -> Unit) {
    var active by remember { mutableIntStateOf(-1) }
    var preview by remember(bands) { mutableStateOf(bands) }
    val ink = MeloColors.accent; val grid = MeloColors.line
    Column(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(4))) {
        LinerNote("Band gains / drag a point")
        Canvas(Modifier.fillMaxWidth().height(MeloSpace.grid(44)).semantics { contentDescription = "Equalizer curve. Use the frequency sliders below for precise adjustment." }
            .pointerInput(bands) {
                detectDragGestures(onDragStart = { position -> active = (position.x / size.width * 4).roundToInt().coerceIn(0, 4) },
                    onDragEnd = { if (active >= 0) onCommit(active, preview[active]); active = -1 }, onDragCancel = { preview = bands; active = -1 }) { change, _ ->
                    change.consume()
                    if (active >= 0) preview = preview.mapIndexed { index, old -> if (index == active) (12 - change.position.y / size.height * 24).roundToInt().coerceIn(-12, 12) else old }
                }
            }) {
            repeat(5) { row -> val y = size.height * row / 4; drawLine(grid, Offset(0f, y), Offset(size.width, y), MeloSpace.hairline.toPx()) }
            val positions = preview.mapIndexed { index, value -> Offset(size.width * index / 4, size.height * (12 - value) / 24) }
            val path = Path()
            positions.forEachIndexed { index, point ->
                if (index == 0) path.moveTo(point.x, point.y) else {
                    val before = positions[index - 1]; val mid = (before.x + point.x) / 2
                    path.cubicTo(mid, before.y, mid, point.y, point.x, point.y)
                }
            }
            drawPath(path, ink, style = Stroke(MeloSpace.grid(1).toPx()))
            positions.forEach { drawCircle(ink, MeloSpace.grid(2).toPx(), it) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            AudioSettings.FREQUENCIES.forEach { frequency -> LinerNote(if (frequency >= 1000) "${frequency / 1000}k" else "$frequency") }
        }
    }
}
