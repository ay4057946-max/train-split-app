package com.personal.trainsplit

data class SearchParams(
    val from: String,
    val to: String,
    val daysAhead: Int,
    val stops: Int,
    val classes: List<String>,
    val minChangeMin: Int
)

data class Card(
    val cls: String,
    val fare: Int,
    val status: String,
    val tatkal: Boolean,
    val ago: String
)

data class TrainRow(
    val no: String,
    val name: String,
    val depTime: String,
    val depStn: String,
    val durMin: Int,
    val arrTime: String,
    val arrStn: String,
    val cards: List<Card>
)

data class Leg(
    val trainNo: String,
    val trainName: String,
    val fromCode: String,
    val toCode: String,
    val depAbs: Long,
    val arrAbs: Long,
    val cls: String,
    val status: String,
    val fare: Int,
    val ago: String
)

data class Itinerary(val legs: List<Leg>)

data class StationCand(val code: String, val frac: Double, val count: Int)

class StopSearch : RuntimeException("stopped")
class BudgetExceeded : RuntimeException("limit")

object Store {
    @Volatile
    var results: String = "No results yet."

    @Volatile
    var log: String = ""

    @Synchronized
    fun addLog(line: String) {
        log = (log + line + "\n").takeLast(3000)
    }

    @Synchronized
    fun reset() {
        results = "Searching..."
        log = ""
    }
}
