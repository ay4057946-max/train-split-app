package com.personal.trainsplit

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class TrainAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: TrainAccessibilityService? = null
        const val IXIGO = "com.ixigo.train.ixitrain"
    }

    @Volatile
    var stopRequested = false

    @Volatile
    var running = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var panel: View? = null
    private var statusView: TextView? = null
    private var nodeCount = 0
    private val routeCache = HashMap<String, List<String>>()

    @Volatile
    private var wantedClasses: List<String> = emptyList()

    // ------------------------------------------------------------ lifecycle

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        showPanel()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        stopRequested = true
        removePanel()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopRequested = true
        removePanel()
        instance = null
        super.onDestroy()
    }

    fun turnOff() {
        stopRequested = true
        removePanel()
        disableSelf()
    }

    // ------------------------------------------------------------ floating panel

    private fun toast(message: String) {
        mainHandler.post { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    fun setStatus(message: String) {
        mainHandler.post { statusView?.text = message }
    }

    private fun removePanel() {
        try {
            val p = panel
            if (p != null) windowManager?.removeView(p)
        } catch (e: Exception) {
            // already gone
        }
        panel = null
        statusView = null
    }

    private fun showPanel() {
        if (panel != null) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val d = resources.displayMetrics.density

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (6 * d).toInt()
            setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6202124"))
                cornerRadius = 14 * d
            }
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = (12 * d).toInt()
        lp.y = (120 * d).toInt()

        val handle = makePanelButton("Train Split (drag)", "#00000000")
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    touchX = e.rawX
                    touchY = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (e.rawX - touchX).toInt()
                    lp.y = startY + (e.rawY - touchY).toInt()
                    try {
                        wm.updateViewLayout(box, lp)
                    } catch (ex: Exception) {
                        // ignore
                    }
                }
            }
            true
        }
        box.addView(handle)

        val status = TextView(this).apply {
            text = "Ready"
            setTextColor(Color.parseColor("#BDC1C6"))
            textSize = 12f
            maxLines = 6
            setPadding((4 * d).toInt(), (2 * d).toInt(), (4 * d).toInt(), (2 * d).toInt())
            layoutParams = LinearLayout.LayoutParams((210 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        statusView = status
        box.addView(status)

        box.addView(makePanelButton("READ SCREEN", "#1A73E8") { readScreen() })
        box.addView(makePanelButton("STOP", "#F9AB00") {
            stopRequested = true
            toast("Stopping...")
        })
        box.addView(makePanelButton("OFF", "#D93025") {
            toast("Screen access turned off")
            turnOff()
        })

        wm.addView(box, lp)
        panel = box
    }

    private fun makePanelButton(label: String, color: String, onClick: (() -> Unit)? = null): TextView {
        val d = resources.displayMetrics.density
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            val ph = (14 * d).toInt()
            val pv = (9 * d).toInt()
            setPadding(ph, pv, ph, pv)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(color))
                cornerRadius = 8 * d
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4 * d).toInt() }
            if (onClick != null) setOnClickListener { onClick() }
        }
    }

    // ------------------------------------------------------------ reading the screen

    private fun readScreen() {
        val root = rootInActiveWindow
        if (root == null) {
            toast("Cannot read this screen")
            return
        }
        val sb = StringBuilder()
        sb.append("PACKAGE: ").append(root.packageName).append('\n')
        nodeCount = 0
        walk(root, 0, sb)
        val text = sb.toString()
        val lines = text.count { it == '\n' }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("screen", text))
        toast("Copied $lines lines. Paste them in Claude.")
    }

    private fun walk(node: AccessibilityNodeInfo?, depth: Int, sb: StringBuilder) {
        if (node == null || depth > 60 || nodeCount > 4000) return
        nodeCount++

        val text = node.text?.toString()?.replace("\n", " ")
        val desc = node.contentDescription?.toString()?.replace("\n", " ")
        val id = node.viewIdResourceName

        if (!text.isNullOrBlank() || !desc.isNullOrBlank() || node.isClickable) {
            val r = Rect()
            node.getBoundsInScreen(r)
            sb.append("  ".repeat(minOf(depth, 20)))
            sb.append(node.className?.toString()?.substringAfterLast('.') ?: "?")
            if (!text.isNullOrBlank()) sb.append(" text=\"").append(text).append('"')
            if (!desc.isNullOrBlank()) sb.append(" desc=\"").append(desc).append('"')
            if (!id.isNullOrBlank()) sb.append(" id=").append(id)
            if (node.isClickable) sb.append(" CLICK")
            sb.append(" [").append(r.left).append(',').append(r.top).append(',')
                .append(r.right).append(',').append(r.bottom).append("]\n")
        }

        for (i in 0 until node.childCount) {
            walk(node.getChild(i), depth + 1, sb)
        }
    }

    // ------------------------------------------------------------ small helpers for automation

    private fun checkStop() {
        if (stopRequested) throw StopSearch()
    }

    private fun pause(ms: Long) {
        var left = ms
        while (left > 0) {
            checkStop()
            val step = if (left > 200) 200L else left
            Thread.sleep(step)
            left -= step
        }
    }

    private fun waitFor(ms: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            checkStop()
            if (cond()) return true
            pause(400)
        }
        return cond()
    }

    private fun isIxigoForeground(): Boolean = rootInActiveWindow?.packageName?.toString() == IXIGO

    private fun collectNodes(n: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>, depth: Int) {
        if (n == null || depth > 60 || out.size > 4000) return
        out.add(n)
        for (i in 0 until n.childCount) collectNodes(n.getChild(i), out, depth + 1)
    }

    private fun allNodes(): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        if (root.packageName?.toString() != IXIGO) return emptyList()
        val out = ArrayList<AccessibilityNodeInfo>()
        collectNodes(root, out, 0)
        return out
    }

    private fun textNodes(): List<Pair<String, AccessibilityNodeInfo>> {
        val out = ArrayList<Pair<String, AccessibilityNodeInfo>>()
        for (n in allNodes()) {
            val t = n.text?.toString()
            if (!t.isNullOrBlank()) out.add(Pair(t.trim(), n))
        }
        return out
    }

    private fun tokens(): List<String> = textNodes().map { it.first }

    private fun topOf(n: AccessibilityNodeInfo): Int {
        val r = Rect()
        n.getBoundsInScreen(r)
        return r.top
    }

    private fun tap(x: Float, y: Float) {
        val path = Path()
        path.moveTo(x, y)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        dispatchGesture(g, null, null)
    }

    private fun clickNode(n: AccessibilityNodeInfo) {
        var cur: AccessibilityNodeInfo? = n
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur.isClickable && cur.isEnabled) {
                if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            }
            cur = cur.parent
            depth++
        }
        val r = Rect()
        n.getBoundsInScreen(r)
        tap(r.centerX().toFloat(), r.centerY().toFloat())
    }

    private fun setText(n: AccessibilityNodeInfo, s: String) {
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun swipe(forward: Boolean) {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val path = Path()
        if (forward) {
            path.moveTo(w / 2, h * 0.75f)
            path.lineTo(w / 2, h * 0.3f)
        } else {
            path.moveTo(w / 2, h * 0.3f)
            path.lineTo(w / 2, h * 0.75f)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 400))
            .build()
        dispatchGesture(g, null, null)
    }

    private fun scroll(forward: Boolean) {
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0L
        for (n in allNodes()) {
            if (!n.isScrollable) continue
            val r = Rect()
            n.getBoundsInScreen(r)
            val area = r.width().toLong() * r.height().toLong()
            if (area > bestArea) {
                bestArea = area
                best = n
            }
        }
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val b = best
        if (b != null && b.performAction(action)) return
        swipe(forward)
    }

    // ------------------------------------------------------------ ixigo screens

    private fun goToMain() {
        for (attempt in 0 until 10) {
            checkStop()
            val toks = tokens()
            if (toks.contains("Search Trains")) return
            if (!isIxigoForeground()) {
                val launch = packageManager.getLaunchIntentForPackage(IXIGO)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        startActivity(launch)
                    } catch (e: Exception) {
                        // ignore
                    }
                }
                pause(2500)
                continue
            }
            val tab = textNodes().firstOrNull { it.first == "Trains" }
            if (tab != null && toks.contains("Flights")) {
                clickNode(tab.second)
                pause(1200)
                continue
            }
            performGlobalAction(GLOBAL_ACTION_BACK)
            pause(900)
        }
        throw IllegalStateException("Could not reach the ixigo Trains search screen. Open it, then press Start again.")
    }

    private fun stationRows(): List<Pair<String, AccessibilityNodeInfo>> {
        val rowRe = Regex("^[A-Z0-9]{2,6} - .+")
        return textNodes().filter { rowRe.matches(it.first) }.sortedBy { topOf(it.second) }
    }

    private fun codeOf(t: String): String = t.substringBefore(" - ")

    private fun setStation(isFrom: Boolean, code: String) {
        if (!tokens().contains("Search Trains")) throw IllegalStateException("Not on the ixigo search screen")
        val rows = stationRows()
        if (rows.size < 2) throw IllegalStateException("Could not find the from/to boxes")
        val target = if (isFrom) rows[0] else rows[1]
        if (target.first.startsWith("$code - ")) return
        clickNode(target.second)
        pause(1200)

        var edit: AccessibilityNodeInfo? = null
        waitFor(8000) {
            edit = allNodes().firstOrNull { it.className?.toString()?.contains("EditText") == true }
            edit != null
        }
        val e = edit ?: throw IllegalStateException("Station search box did not open")
        setText(e, code)
        pause(1500)

        var rowNode: AccessibilityNodeInfo? = null
        val found = waitFor(10000) {
            rowNode = textNodes().firstOrNull { it.first.startsWith("$code - ") }?.second
            rowNode != null
        }
        val rn = rowNode
        if (!found || rn == null) throw IllegalStateException("Station $code not found in ixigo")
        clickNode(rn)
        pause(1200)
        if (!waitFor(6000) { tokens().contains("Search Trains") }) {
            throw IllegalStateException("ixigo did not accept station $code")
        }
    }

    private fun waitResults(): Boolean {
        return waitFor(35000) {
            val t = tokens()
            t.any { it.startsWith("₹") } || t.any { it.contains("no trains", true) }
        }
    }

    private fun selectDate(day: Long) {
        val date = LocalDate.ofEpochDay(day)
        val chip = DateTimeFormatter.ofPattern("EEE, dd", Locale.ENGLISH).format(date)
        val headerRe = Regex("^[A-Za-z]{3}, \\d{2} [A-Za-z]{3,4}$")
        fun header(): String? =
            textNodes().firstOrNull { headerRe.matches(it.first) && topOf(it.second) < 260 }?.first

        val h = header()
        if (h != null && h.startsWith(chip)) return
        val node = textNodes().firstOrNull { it.first == chip }
            ?: throw IllegalStateException("Date $chip is not in ixigo's date strip (use 0 to 15 days ahead)")
        clickNode(node.second)
        pause(1800)
        waitFor(8000) { header()?.startsWith(chip) == true }
        pause(1500)
        waitResults()
    }

    // Some seat cards only say "Click to Refresh". Tap the ones for classes we want, then wait.
    private fun refreshStale() {
        for (round in 0 until 2) {
            val all = textNodes()
            val stale = all.filter { it.first.equals("Click to Refresh", true) }
            if (stale.isEmpty()) return
            var clicked = 0
            for (s in stale) {
                if (clicked >= 6) break
                checkStop()
                val r = Rect()
                s.second.getBoundsInScreen(r)
                var cls: String? = null
                var bestGap = Int.MAX_VALUE
                for (c in all) {
                    val cr = Rect()
                    c.second.getBoundsInScreen(cr)
                    val gap = r.top - cr.top
                    if (gap in 1..160 && Math.abs(cr.left - r.left) < 40 && gap < bestGap && c.first.length <= 3) {
                        cls = c.first
                        bestGap = gap
                    }
                }
                if (cls != null && wantedClasses.isNotEmpty() && !wantedClasses.contains(cls)) continue
                clickNode(s.second)
                clicked++
                pause(1300)
            }
            if (clicked == 0) return
            pause(2500)
        }
    }

    private fun readAllTrains(): List<TrainRow> {
        var rows: List<TrainRow> = emptyList()
        var lastSig = 0
        var same = 0
        for (i in 0 until 14) {
            checkStop()
            refreshStale()
            val toks = tokens()
            rows = Parser.merge(rows + Parser.parseTrains(toks))
            val sig = toks.joinToString("|").hashCode()
            if (i > 0 && sig == lastSig) {
                same++
                if (same >= 2) break
            } else {
                same = 0
            }
            lastSig = sig
            scroll(true)
            pause(1000)
        }
        return rows
    }

    private fun searchPairUi(from: String, to: String, day: Long): List<TrainRow> {
        goToMain()
        val cur = stationRows()
        if (cur.size >= 2) {
            val curFrom = codeOf(cur[0].first)
            val curTo = codeOf(cur[1].first)
            if (from == curTo && to == curFrom) {
                val swap = allNodes().firstOrNull { it.contentDescription?.toString() == "Swap stations" }
                if (swap != null) {
                    clickNode(swap)
                    pause(1200)
                }
            } else if (from == curTo) {
                setStation(false, to)
                setStation(true, from)
            } else {
                setStation(true, from)
                setStation(false, to)
            }
        } else {
            setStation(true, from)
            setStation(false, to)
        }
        val btn = textNodes().firstOrNull { it.first == "Search Trains" }?.second
            ?: throw IllegalStateException("Search Trains button not found")
        clickNode(btn)
        pause(2500)
        if (!waitResults()) return emptyList()
        selectDate(day)
        return readAllTrains()
    }

    private fun findTrainNode(no: String): AccessibilityNodeInfo? =
        textNodes().firstOrNull { it.first == no }?.second

    private fun bringTrainIntoView(no: String): AccessibilityNodeInfo? {
        findTrainNode(no)?.let { return it }
        for (i in 0 until 20) {
            scroll(false)
            pause(800)
            findTrainNode(no)?.let { return it }
        }
        for (i in 0 until 20) {
            scroll(true)
            pause(800)
            findTrainNode(no)?.let { return it }
        }
        return null
    }

    private fun routeOfUi(row: TrainRow): List<String>? {
        val cached = routeCache[row.no]
        if (cached != null) return cached
        setStatus("Reading route of ${row.no}")
        val numNode = bringTrainIntoView(row.no) ?: return null
        val numTop = topOf(numNode)
        val sched = textNodes()
            .filter { it.first == "Schedule" }
            .filter { topOf(it.second) >= numTop - 40 && topOf(it.second) <= numTop + 300 }
            .minByOrNull { topOf(it.second) }
            ?: return null
        clickNode(sched.second)
        pause(1500)
        if (!waitFor(10000) { tokens().contains("Station Name") }) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            pause(1000)
            return null
        }
        val codes = ArrayList<String>()
        var same = 0
        for (i in 0 until 14) {
            val before = codes.size
            for (c in Parser.stationCodes(tokens())) {
                if (!codes.contains(c)) codes.add(c)
            }
            if (i > 0 && codes.size == before) {
                same++
                if (same >= 2) break
            } else {
                same = 0
            }
            scroll(true)
            pause(900)
        }
        performGlobalAction(GLOBAL_ACTION_BACK)
        pause(1200)
        waitFor(10000) { tokens().any { it.startsWith("₹") } }
        if (codes.size >= 2) routeCache[row.no] = codes
        return if (codes.size >= 2) codes else null
    }

    // ------------------------------------------------------------ the search itself

    fun startSearch(p: SearchParams) {
        if (running) {
            toast("A search is already running")
            return
        }
        stopRequested = false
        running = true
        wantedClasses = p.classes
        routeCache.clear()
        Store.reset()
        Store.addLog("Started: ${p.from} to ${p.to}, ${p.daysAhead} day(s) ahead, up to ${p.stops} stop(s)")
        setStatus("Starting...")
        Thread {
            try {
                runSearch(p)
            } catch (e: StopSearch) {
                Store.addLog("Stopped by you")
                Store.results = "Stopped. See progress below."
                setStatus("Stopped")
            } catch (e: Exception) {
                Store.addLog("Problem: ${e.message}")
                Store.results = "Problem: ${e.message}"
                setStatus("Problem: ${e.message}")
            } finally {
                running = false
            }
        }.start()
    }

    private fun runSearch(p: SearchParams) {
        if (!waitFor(20000) { isIxigoForeground() }) {
            throw IllegalStateException("ixigo did not open")
        }
        pause(1500)
        val today = LocalDate.now().toEpochDay()
        var failures = 0
        val source = object : PairSource {
            override fun search(from: String, to: String, epochDay: Long): List<TrainRow> {
                setStatus("Checking $from to $to")
                try {
                    val rows = searchPairUi(from, to, epochDay)
                    failures = 0
                    return rows
                } catch (e: IllegalStateException) {
                    failures++
                    Store.addLog("Skipped $from to $to: ${e.message}")
                    if (failures >= 3) throw e
                    return emptyList()
                }
            }

            override fun routeOf(row: TrainRow): List<String>? = routeOfUi(row)

            override fun log(message: String) {
                Store.addLog(message)
            }

            override fun checkStop() {
                this@TrainAccessibilityService.checkStop()
            }
        }
        val planner = Planner(source, p, today)
        planner.run()
        val text = Fmt.itineraries(planner.results, p)
        Store.results = text
        Store.addLog("Done after ${planner.searchesDone} searches")
        setStatus(
            if (planner.results.isEmpty()) "Done: nothing found. Open Train Split app."
            else "Done: ${planner.results.size} option(s). Open Train Split app."
        )
    }
}
