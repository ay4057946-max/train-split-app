package com.personal.trainsplit

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object Fmt {
    private val dayFmt = DateTimeFormatter.ofPattern("EEE dd MMM", Locale.ENGLISH)

    fun abs(a: Long): String {
        val date = LocalDate.ofEpochDay(Math.floorDiv(a, 1440L))
        val m = Math.floorMod(a, 1440L).toInt()
        return dayFmt.format(date) + " " + two(m / 60) + ":" + two(m % 60)
    }

    private fun two(n: Int): String = if (n < 10) "0$n" else n.toString()

    fun dur(mins: Long): String = (mins / 60).toString() + "h " + two((mins % 60).toInt()) + "m"

    private fun seats(status: String): Int {
        val m = Regex("\\d+").find(status)
        return if (m == null) 9999 else m.value.toInt()
    }

    fun itineraries(list: List<Itinerary>, p: SearchParams): String {
        if (list.isEmpty()) {
            return "No confirmed combination found for ${p.from} to ${p.to}.\n" +
                "Try more stops, other classes, or another date."
        }
        val sorted = list.sortedWith(
            compareBy<Itinerary>({ it.legs.size }, { totalMin(it) }, { it.legs.sumOf { l -> l.fare } })
        )
        val sb = StringBuilder()
        sb.append("Found ").append(sorted.size).append(" option(s) for ")
            .append(p.from).append(" to ").append(p.to).append("\n")
        var n = 1
        for (itn in sorted) {
            val total = itn.legs.sumOf { l -> l.fare }
            sb.append("\n#").append(n).append("  ").append(itn.legs.size).append(" ticket(s)  |  ")
                .append(dur(totalMin(itn))).append("  |  Rs ").append(total).append("\n")
            var k = 1
            for (leg in itn.legs) {
                sb.append(" ").append(k).append(") ").append(leg.trainNo).append(" ").append(leg.trainName)
                    .append("\n    ").append(leg.fromCode).append(" -> ").append(leg.toCode)
                    .append("  ").append(abs(leg.depAbs)).append(" -> ").append(abs(leg.arrAbs))
                    .append("\n    ").append(leg.cls).append(" ").append(leg.status)
                    .append("  Rs ").append(leg.fare)
                if (leg.ago.isNotBlank()) sb.append("  (").append(leg.ago).append(")")
                sb.append("\n")
                if (k < itn.legs.size) {
                    val next = itn.legs[k]
                    val wait = next.depAbs - leg.arrAbs
                    if (next.trainNo == leg.trainNo) {
                        sb.append("    Same train: change seat at ").append(leg.toCode).append("\n")
                    } else {
                        sb.append("    Change at ").append(leg.toCode).append(": wait ").append(dur(wait)).append("\n")
                    }
                }
                k++
            }
            if (itn.legs.size > 1) {
                var best = 0
                for (j in itn.legs.indices) {
                    if (seats(itn.legs[j].status) < seats(itn.legs[best].status)) best = j
                }
                sb.append(" Book ticket ").append(best + 1).append(" first (fewest seats).\n")
            }
            n++
        }
        return sb.toString()
    }

    private fun totalMin(it: Itinerary): Long = it.legs.last().arrAbs - it.legs.first().depAbs
}
