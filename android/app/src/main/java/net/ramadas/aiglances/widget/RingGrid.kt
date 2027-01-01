package net.ramadas.aiglances.widget

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/** How the ring style divides a widget. All sizes are in dp. */
data class RingGrid(
    val columns: Int,
    val rows: Int,
    /** Of every outer ring: neighbors are equally large, whatever they show. */
    val diameter: Float,
    val hasLabels: Boolean,
) {
    val capacity: Int get() = columns * rows

    companion object {
        /** With its gap this is the smallest comfortable tap target. */
        const val MIN_DIAMETER = 40f

        /** Only to show a provider that would be left out otherwise. Below this the rings and the logo run together. */
        const val MIN_TIGHT = 36f
        const val MAX_DIAMETER = 96f

        /** Labels only come with rings that stay at least this large beside them. */
        const val MIN_LABELED = 48f
        private const val MIN_GAP = 8f
        private const val TIGHT_GAP = 4f

        /** Large rings get wider gaps: 12% of the ring, or 6% when it is tight. */
        private const val GAP_GROWTH = 0.015f

        /** Another row has to make the rings this much larger. Otherwise they stay side by side. */
        private const val WORTH_A_ROW = 1.2f

        /**
         * The largest rings that show all [count] providers, or as many of the smallest as fit. [labelHeight] is what a
         * line of text below a ring takes, or null for no labels.
         */
        fun of(count: Int, width: Float, height: Float, labelHeight: Float?): RingGrid {
            labelHeight?.let { label -> largest(count, width, height, label).takeIf { it.diameter >= MIN_LABELED } }?.let { return it }
            largest(count, width, height, 0f).takeIf { it.diameter >= MIN_DIAMETER }?.let { return it }
            largest(count, width, height, 0f, TIGHT_GAP).takeIf { it.diameter >= MIN_TIGHT }?.let { return it }
            fun fits(space: Float) = floor(space / (MIN_TIGHT + TIGHT_GAP)).toInt().coerceAtLeast(1)
            return RingGrid(fits(width), fits(height), diameter(width / fits(width), height / fits(height), TIGHT_GAP), hasLabels = false)
        }

        private fun largest(count: Int, width: Float, height: Float, label: Float, gap: Float = MIN_GAP): RingGrid =
            (1..count).map { rows ->
                val columns = ceil(count / rows.toFloat()).toInt()
                RingGrid(columns, rows, diameter(width / columns, height / rows - label, gap), hasLabels = label > 0)
            }.reduce { best, next -> if (next.diameter > best.diameter * WORTH_A_ROW) next else best }

        /** Even numbers, so that the sizes a launcher asks for more often share their pictures. */
        private fun diameter(width: Float, height: Float, gap: Float): Float {
            val space = min(width, height)
            return (floor(min(space - gap, space / (1 + gap * GAP_GROWTH)) / 2) * 2).coerceIn(24f, MAX_DIAMETER)
        }
    }
}
