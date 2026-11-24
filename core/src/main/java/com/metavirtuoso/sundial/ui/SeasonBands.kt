package com.metavirtuoso.sundial.ui

import com.metavirtuoso.sundial.astronomy.Astronomy
import com.metavirtuoso.sundial.astronomy.Zodiac
import java.time.LocalDate

/**
 * Seasons of the civil year (northern names) with soft edges: within [BLEND_DAYS] of a solstice or
 * equinox the outgoing season fades into the incoming one instead of switching at a hard line.
 */
internal object SeasonBands {
    const val BLEND_DAYS = 12.0

    data class Mix(val from: Zodiac.Season, val to: Zodiac.Season, val amount: Double)

    /** Year fractions at which spring, summer, fall and winter begin. */
    fun starts(year: Int): List<Pair<Double, Zodiac.Season>> {
        val days = Astronomy.daysInYear(year).toDouble()
        fun fraction(month: Int, day: Int) = (LocalDate.of(year, month, day).dayOfYear - 1) / days
        return listOf(
            fraction(3, 21) to Zodiac.Season.SPRING,
            fraction(6, 21) to Zodiac.Season.SUMMER,
            fraction(9, 23) to Zodiac.Season.FALL,
            fraction(12, 22) to Zodiac.Season.WINTER,
        )
    }

    fun mixAt(fraction: Double, starts: List<Pair<Double, Zodiac.Season>>, daysInYear: Int): Mix {
        val halfWidth = BLEND_DAYS / daysInYear
        val count = starts.size
        for (index in 0 until count) {
            val entry = starts[index]
            var offset = fraction - entry.first
            offset -= kotlin.math.floor(offset + .5)
            if (kotlin.math.abs(offset) < halfWidth) {
                val previous = starts[(index + count - 1) % count].second
                val t = (offset + halfWidth) / (2 * halfWidth)
                return Mix(previous, entry.second, t * t * (3 - 2 * t))
            }
        }
        var season = starts[count - 1].second
        for (index in count - 1 downTo 0) {
            val entry = starts[index]
            if (fraction >= entry.first) {
                season = entry.second
                break
            }
        }
        return Mix(season, season, 0.0)
    }
}
