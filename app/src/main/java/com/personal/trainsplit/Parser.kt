package com.personal.trainsplit

object Parser {

    private val classNames = setOf("SL", "3A", "3E", "2A", "1A", "2S", "CC", "EC", "EA", "FC")
    private val trainNoRe = Regex("^\\d{5}$")
    private val timeRe = Regex("^\\d{1,2}:\\d{2}$")
    private val codeRe = Regex("^[A-Z0-9]{2,6}$")
    private val durHm = Regex("^(\\d+)h(?: (\\d+)m)?$")
    private val durM = Regex("^(\\d+)m$")
    private val agoRe = Regex("(?i)^.*\\bago$|^just now$")
    private val availRe = Regex("(?i)^(avl|available|cnf|curr_avbl)\\b.*")
    private val stationRe = Regex("^\\(([A-Za-z0-9]+)\\)$")

    private class Builder(val no: String, val name: String) {
        var depTime: String? = null
        var depStn: String? = null
        var dur: Int = -1
        var arrTime: String? = null
        var arrStn: String? = null
        val cards = ArrayList<Card>()
        var curCls: String? = null
        var curTatkal = false
        var curFare = -1
        var curAgo = ""

        fun build(): TrainRow? {
            val dt = depTime
            val ds = depStn
            val at = arrTime
            val ast = arrStn
            if (dt == null || ds == null || at == null || ast == null || dur < 0) return null
            return TrainRow(no, name, dt, ds, dur, at, ast, cards.toList())
        }
    }

    fun minutesOf(time: String): Int {
        val parts = time.split(":")
        return parts[0].toInt() * 60 + parts[1].toInt()
    }

    fun isAvailable(status: String): Boolean = availRe.matches(status.trim())

    fun stationCodes(tokens: List<String>): List<String> {
        val out = ArrayList<String>()
        for (t in tokens) {
            val m = stationRe.matchEntire(t.trim())
            if (m != null) {
                val c = m.groupValues[1].uppercase()
                if (!out.contains(c)) out.add(c)
            }
        }
        return out
    }

    private fun parseDuration(t: String): Int {
        val a = durHm.matchEntire(t)
        if (a != null) {
            val h = a.groupValues[1].toInt()
            val m = if (a.groupValues[2].isEmpty()) 0 else a.groupValues[2].toInt()
            return h * 60 + m
        }
        val b = durM.matchEntire(t)
        if (b != null) return b.groupValues[1].toInt()
        return -1
    }

    fun parseTrains(tokens: List<String>): List<TrainRow> {
        val out = ArrayList<TrainRow>()
        var b: Builder? = null
        var lastAgo = ""
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i].trim()
            if (trainNoRe.matches(t) && i + 1 < tokens.size && !timeRe.matches(tokens[i + 1].trim())) {
                val done = b?.build()
                if (done != null) out.add(done)
                b = Builder(t, tokens[i + 1].trim())
                lastAgo = ""
                i += 2
                continue
            }
            val cur = b
            if (cur != null) feed(cur, t, lastAgo)?.let { lastAgo = it }
            i++
        }
        val last = b?.build()
        if (last != null) out.add(last)
        return merge(out)
    }

    // Returns a new "ago" text if this token was one, else null.
    private fun feed(cur: Builder, t: String, lastAgo: String): String? {
        if (cur.depTime == null) {
            if (timeRe.matches(t)) cur.depTime = t
            return null
        }
        if (cur.depStn == null) {
            if (codeRe.matches(t)) cur.depStn = t
            return null
        }
        if (cur.dur < 0) {
            cur.dur = parseDuration(t)
            return null
        }
        if (cur.arrTime == null) {
            if (timeRe.matches(t)) cur.arrTime = t
            return null
        }
        if (cur.arrStn == null) {
            if (codeRe.matches(t)) cur.arrStn = t
            return null
        }
        if (agoRe.matches(t)) return t
        if (cur.curCls == null) {
            if (classNames.contains(t)) {
                cur.curCls = t
                cur.curTatkal = false
                cur.curFare = -1
                cur.curAgo = lastAgo
            }
            return null
        }
        if (t == "Tatkal") {
            cur.curTatkal = true
        } else if (t.startsWith("₹")) {
            val digits = t.filter { it.isDigit() }
            cur.curFare = if (digits.isEmpty()) 0 else digits.toInt()
        } else if (cur.curFare >= 0) {
            cur.cards.add(Card(cur.curCls ?: "?", cur.curFare, t, cur.curTatkal, cur.curAgo))
            cur.curCls = null
        }
        return null
    }

    fun merge(rows: List<TrainRow>): List<TrainRow> {
        val map = LinkedHashMap<String, TrainRow>()
        for (r in rows) {
            val old = map[r.no]
            if (old == null) {
                map[r.no] = r
            } else {
                val cards = LinkedHashMap<String, Card>()
                for (c in old.cards) cards[c.cls + c.tatkal] = c
                for (c in r.cards) cards[c.cls + c.tatkal] = c
                map[r.no] = old.copy(cards = cards.values.toList())
            }
        }
        return map.values.toList()
    }
}
