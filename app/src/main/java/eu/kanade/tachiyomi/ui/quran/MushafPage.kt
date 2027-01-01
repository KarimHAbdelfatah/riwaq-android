package eu.kanade.tachiyomi.ui.quran

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import eu.kanade.tachiyomi.data.quran.Quran

/** One printed page. Every line holds the same words as in the Madinah Mushaf. */
@Composable
fun MushafPage(
    quran: Quran,
    typeface: Typeface,
    page: Int,
    colors: MushafColors,
    selectedAyah: Int?,
    onClick: () -> Unit,
    onLongClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val width = constraints.maxWidth.toFloat()
        // On its side, the phone is too low for a whole page, so the page scrolls
        val sideways = constraints.maxWidth > constraints.maxHeight
        val height = if (sideways) width * SCROLLING_RATIO else constraints.maxHeight.toFloat()
        val layout = remember(page, width, height) { PageLayout(quran, typeface, page, width, height) }
        val description = remember(page) {
            layout.words.joinToString(" ") { it.text }
        }

        Canvas(
            modifier = (if (sideways) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .fillMaxWidth()
                .then(if (sideways) Modifier.height(with(density) { height.toDp() }) else Modifier.fillMaxSize())
                .semantics { contentDescription = description }
                .pointerInput(layout) {
                    detectTapGestures(
                        onTap = { currentOnClick() },
                        onLongPress = { at -> layout.ayahAt(at.x, at.y)?.let { currentOnLongClick(it) } },
                    )
                },
        ) {
            drawIntoCanvas { canvas ->
                layout.draw(canvas.nativeCanvas, colors, selectedAyah)
            }
        }
    }
}

private class PageLayout(
    quran: Quran,
    typeface: Typeface,
    page: Int,
    width: Float,
    height: Float,
) {

    class Placed(val text: String, val x: Float, val width: Float, val top: Float, val ayah: Int?, val isEnd: Boolean)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        this.typeface = typeface
        textSize = MEASURE_SIZE
    }

    val words: List<Placed>
    private val frames: List<RectF>
    private val lineHeight: Float
    private val baseline: Float

    init {
        val lines = quran.pages[page].map { line ->
            when (line) {
                is Quran.Line.Header -> Row(listOf("سُورَةُ", quran.surahs[line.surah - 1].arabic), isHeader = true)
                is Quran.Line.Basmalah -> Row(quran.basmalah)
                is Quran.Line.Text -> Row(line.words.map { it.text }, line.words)
            }
        }
        val space = paint.measureText(" ")
        val widths = lines.map { row -> row.words.map(paint::measureText) }
        val natural = widths.map { it.sum() + space * (it.size - 1) }
        val widest = natural.max()

        // The widest line fills the page, and every other line of the page gets the same size
        val rows = LINES_PER_PAGE
        val size = minOf(width / widest, height / rows / LINE_SPACING / MEASURE_SIZE)
        lineHeight = minOf(height / rows, size * MEASURE_SIZE * LINE_SPACING_MAX)
        baseline = lineHeight / 2 + size * MEASURE_SIZE * BASELINE_SHIFT
        val pageWidth = widest * size
        val right = (width + pageWidth) / 2
        val top = (height - lineHeight * lines.size) / 2

        val placed = mutableListOf<Placed>()
        val headers = mutableListOf<RectF>()
        lines.forEachIndexed { index, row ->
            val lineTop = top + index * lineHeight
            // The first two pages and short lines stand in the middle, as in print
            val fill = row.source != null && lines.size == LINES_PER_PAGE && natural[index] > widest * SHORT_LINE
            val gap = if (fill && row.words.size > 1) (pageWidth - widths[index].sum() * size) / (row.words.size - 1) else space * size
            var x = if (fill) right else (width + natural[index] * size) / 2
            row.words.forEachIndexed { i, word ->
                val wordWidth = widths[index][i] * size
                x -= wordWidth
                placed += Placed(word, x, wordWidth, lineTop, row.source?.get(i)?.ayah, row.source?.get(i)?.isEnd == true)
                x -= gap
            }
            if (row.isHeader) {
                headers += RectF(right - pageWidth, lineTop + lineHeight * 0.1f, right, lineTop + lineHeight * 0.9f)
            }
        }
        words = placed
        frames = headers
        paint.textSize = MEASURE_SIZE * size
    }

    fun ayahAt(x: Float, y: Float): Int? = words
        .filter { it.ayah != null && y >= it.top && y < it.top + lineHeight }
        .minByOrNull { maxOf(it.x - x, x - it.x - it.width, 0f) }
        ?.ayah

    fun draw(canvas: android.graphics.Canvas, colors: MushafColors, selectedAyah: Int?) {
        if (selectedAyah != null) {
            paint.style = Paint.Style.FILL
            paint.color = colors.accent.copy(alpha = 0.18f).toArgb()
            words.filter { it.ayah == selectedAyah }.groupBy { it.top }.forEach { (top, line) ->
                canvas.drawRect(line.minOf { it.x }, top, line.maxOf { it.x + it.width }, top + lineHeight, paint)
            }
        }
        frames.forEach { frame ->
            paint.style = Paint.Style.FILL
            paint.color = colors.accent.copy(alpha = 0.10f).toArgb()
            canvas.drawRoundRect(frame, lineHeight * 0.2f, lineHeight * 0.2f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = lineHeight * 0.03f
            paint.color = colors.accent.toArgb()
            canvas.drawRoundRect(frame, lineHeight * 0.2f, lineHeight * 0.2f, paint)
        }
        paint.style = Paint.Style.FILL
        words.forEach { word ->
            paint.color = (if (word.isEnd) colors.accent else colors.ink).toArgb()
            canvas.drawText(word.text, word.x, word.top + baseline, paint)
        }
    }

    private class Row(val words: List<String>, val source: List<Quran.Word>? = null, val isHeader: Boolean = false)
}

private const val LINES_PER_PAGE = 15
private const val MEASURE_SIZE = 100f
private const val LINE_SPACING = 1.75f
private const val LINE_SPACING_MAX = 2.5f
private const val BASELINE_SHIFT = 0.22f
private const val SHORT_LINE = 0.72f
private const val SCROLLING_RATIO = 1.65f
