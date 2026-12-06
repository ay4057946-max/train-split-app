package com.personal.trainsplit

interface PairSource {
    fun search(from: String, to: String, epochDay: Long): List<TrainRow>
    fun routeOf(row: TrainRow): List<String>?
    fun log(message: String)
    fun checkStop()
}

class Planner(
    private val src: PairSource,
    private val p: SearchParams,
    private val today: Long,
    private val maxSearches: Int = 30,
    private val maxRoutes: Int = 8,
    private val maxResults: Int = 4
) {
    val results = ArrayList<Itinerary>()
    var searchesDone = 0
        private set
    var limitHit = false
        private set

    private val seen = HashSet<String>()
    private val cache = HashMap<String, List<TrainRow>>()
    private var candidates: List<StationCand> = emptyList()

    private fun pair(from: String, to: String, day: Long): List<TrainRow> {
        val key = "$from>$to@$day"
        val cached = cache[key]
        if (cached != null) return cached
        if (searchesDone >= maxSearches) throw BudgetExceeded()
        src.checkStop()
        searchesDone++
        src.log("Search $searchesDone: $from to $to")
        val rows = src.search(from, to, day)
        cache[key] = rows
        return rows
    }

    private fun classRank(c: String): Int {
        val i = p.classes.indexOf(c)
        return if (i < 0) 99 else i
    }

    private fun options(from: String, to: String, day: Long): List<Leg> {
        val rows = pair(from, to, day)
        val out = ArrayList<Leg>()
        for (r in rows) {
            val dep = day * 1440L + Parser.minutesOf(r.depTime)
            val arr = dep + r.durMin
            for (c in r.cards) {
                if (c.tatkal) continue
                if (!Parser.isAvailable(c.status)) continue
                if (p.classes.isNotEmpty() && !p.classes.contains(c.cls)) continue
                out.add(Leg(r.no, r.name, r.depStn, r.arrStn, dep, arr, c.cls, c.status, c.fare, c.ago))
            }
        }
        return out.sortedWith(compareBy<Leg>({ it.arrAbs }, { classRank(it.cls) })).distinctBy { it.trainNo }
    }

    private fun valid(prev: Leg, next: Leg): Boolean {
        val gap = next.depAbs - prev.arrAbs
        if (gap > 24 * 60) return false
        return if (next.trainNo == prev.trainNo) gap >= 0 else gap >= p.minChangeMin
    }

    private fun nextLegs(prev: Leg, from: String, to: String): List<Leg> {
        val d0 = Math.floorDiv(prev.arrAbs, 1440L)
        for (day in d0..(d0 + 1)) {
            val ok = options(from, to, day).filter { valid(prev, it) }
            if (ok.isNotEmpty()) return ok
        }
        return emptyList()
    }

    private fun add(legs: List<Leg>) {
        val key = legs.joinToString("|") { it.trainNo + it.fromCode + it.toCode + it.depAbs }
        if (seen.add(key)) results.add(Itinerary(legs))
    }

    private fun extend(prev: Leg?, from: String, legs: List<Leg>, stopsLeft: Int, minFrac: Double) {
        if (results.size >= maxResults) return
        val day0 = today + p.daysAhead
        if (stopsLeft == 0) {
            val opts = if (prev == null) options(from, p.to, day0) else nextLegs(prev, from, p.to)
            for (o in opts.take(3)) add(legs + o)
            return
        }
        val limit = if (legs.isEmpty()) 12 else 6
        var tried = 0
        for (b in candidates) {
            if (b.frac <= minFrac) continue
            if (tried >= limit) break
            tried++
            val opts = if (prev == null) options(from, b.code, day0) else nextLegs(prev, from, b.code)
            for (o in opts.take(2)) {
                extend(o, b.code, legs + o, stopsLeft - 1, b.frac)
                if (results.size >= maxResults) return
            }
        }
    }

    private fun buildCandidates(rows: List<TrainRow>): List<StationCand> {
        val agg = HashMap<String, MutableList<Double>>()
        for (r in rows.take(maxRoutes).asReversed()) {
            src.checkStop()
            val route = src.routeOf(r) ?: continue
            val ia = route.indexOf(r.depStn)
            val ic = route.indexOf(r.arrStn)
            if (ia < 0 || ic < 0 || ic - ia < 2) continue
            for (k in (ia + 1) until ic) {
                val code = route[k]
                if (code == p.from || code == p.to) continue
                agg.getOrPut(code) { ArrayList() }.add((k - ia).toDouble() / (ic - ia))
            }
        }
        return agg.map { StationCand(it.key, it.value.average(), it.value.size) }
            .sortedWith(compareBy<StationCand>({ -it.count }, { Math.abs(it.frac - 0.5) }))
    }

    fun run() {
        val day0 = today + p.daysAhead
        try {
            val direct = options(p.from, p.to, day0)
            if (direct.isNotEmpty()) {
                src.log("A direct confirmed seat exists")
                for (o in direct.take(5)) add(listOf(o))
                return
            }
            if (p.stops <= 0) return
            val rows = cache["${p.from}>${p.to}@$day0"] ?: emptyList()
            if (rows.isEmpty()) {
                src.log("No direct trains found, so no route to split")
                return
            }
            src.log("Reading routes of ${minOf(rows.size, maxRoutes)} trains")
            candidates = buildCandidates(rows)
            src.log("Intermediate stations to try: " + candidates.take(12).joinToString(", ") { it.code })
            for (s in 1..p.stops) {
                src.log("Trying $s intermediate station(s)")
                extend(null, p.from, emptyList(), s, -1.0)
                if (results.isNotEmpty()) break
            }
        } catch (e: BudgetExceeded) {
            limitHit = true
            src.log("Search limit reached ($maxSearches searches)")
        }
    }
}
