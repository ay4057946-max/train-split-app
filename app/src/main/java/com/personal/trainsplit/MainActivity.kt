package com.personal.trainsplit

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var fromBox: EditText
    private lateinit var toBox: EditText
    private lateinit var daysBox: EditText
    private lateinit var stopsBox: EditText
    private lateinit var classBox: EditText
    private lateinit var changeBox: EditText
    private val handler = Handler(Looper.getMainLooper())
    private var visible = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!visible) return
            refresh()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val prefs = getSharedPreferences("p", Context.MODE_PRIVATE)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        column.addView(TextView(this).apply {
            text = "Train Split"
            textSize = 26f
        })

        status = TextView(this).apply {
            textSize = 16f
            setPadding(0, pad / 2, 0, pad / 2)
        }
        column.addView(status)

        column.addView(makeButton("1. Turn on screen access") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        column.addView(makeButton("If it is greyed out: open app info") {
            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            i.data = Uri.parse("package:$packageName")
            startActivity(i)
        })

        column.addView(label("From station code (example: KOTA)"))
        fromBox = field(prefs.getString("from", "") ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        column.addView(fromBox)

        column.addView(label("To station code (example: PNBE)"))
        toBox = field(prefs.getString("to", "") ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        column.addView(toBox)

        column.addView(label("Days from today (0 = today, up to 15)"))
        daysBox = field(prefs.getString("days", "1") ?: "1", InputType.TYPE_CLASS_NUMBER)
        column.addView(daysBox)

        column.addView(label("Max intermediate stations (1 or 2)"))
        stopsBox = field(prefs.getString("stops", "1") ?: "1", InputType.TYPE_CLASS_NUMBER)
        column.addView(stopsBox)

        column.addView(label("Classes you accept, comma separated (SL,3A,3E,2A,1A)"))
        classBox = field(prefs.getString("classes", "SL,3A") ?: "SL,3A", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        column.addView(classBox)

        column.addView(label("Minimum time to change trains (minutes)"))
        changeBox = field(prefs.getString("change", "60") ?: "60", InputType.TYPE_CLASS_NUMBER)
        column.addView(changeBox)

        column.addView(makeButton("START SEARCH") { startSearch() })
        column.addView(makeButton("Stop search") {
            val s = TrainAccessibilityService.instance
            if (s != null) s.stopRequested = true
        })
        column.addView(makeButton("Turn everything off") {
            val service = TrainAccessibilityService.instance
            if (service != null) {
                service.turnOff()
            } else {
                Toast.makeText(this, "Already off", Toast.LENGTH_SHORT).show()
            }
            refresh()
        })
        column.addView(makeButton("Copy results") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("results", Store.results + "\n\n" + Store.log))
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
        })

        output = TextView(this).apply {
            textSize = 14f
            setPadding(0, pad, 0, 0)
            setTextIsSelectable(true)
        }
        column.addView(output)

        setContentView(ScrollView(this).apply { addView(column) })
    }

    override fun onResume() {
        super.onResume()
        visible = true
        refresh()
        handler.postDelayed(ticker, 2000)
    }

    override fun onPause() {
        visible = false
        super.onPause()
    }

    private fun startSearch() {
        val service = TrainAccessibilityService.instance
        if (service == null) {
            Toast.makeText(this, "Turn on screen access first", Toast.LENGTH_LONG).show()
            return
        }
        val from = fromBox.text.toString().trim().uppercase()
        val to = toBox.text.toString().trim().uppercase()
        val days = daysBox.text.toString().trim().toIntOrNull()
        val stops = stopsBox.text.toString().trim().toIntOrNull()
        val change = changeBox.text.toString().trim().toIntOrNull()
        val classes = classBox.text.toString().uppercase().split(",", " ")
            .map { it.trim() }.filter { it.isNotEmpty() }

        if (from.isEmpty() || to.isEmpty() || from == to) {
            Toast.makeText(this, "Enter two different station codes", Toast.LENGTH_LONG).show()
            return
        }
        if (days == null || days < 0 || days > 15) {
            Toast.makeText(this, "Days must be 0 to 15", Toast.LENGTH_LONG).show()
            return
        }
        if (stops == null || stops < 1 || stops > 2) {
            Toast.makeText(this, "Intermediate stations must be 1 or 2", Toast.LENGTH_LONG).show()
            return
        }
        if (change == null || change < 0) {
            Toast.makeText(this, "Enter the change time in minutes", Toast.LENGTH_LONG).show()
            return
        }
        if (service.running) {
            Toast.makeText(this, "A search is already running", Toast.LENGTH_LONG).show()
            return
        }

        getSharedPreferences("p", Context.MODE_PRIVATE).edit()
            .putString("from", from).putString("to", to).putString("days", days.toString())
            .putString("stops", stops.toString()).putString("classes", classBox.text.toString())
            .putString("change", change.toString()).apply()

        val launch = packageManager.getLaunchIntentForPackage(TrainAccessibilityService.IXIGO)
        if (launch == null) {
            Toast.makeText(this, "ixigo app not found", Toast.LENGTH_LONG).show()
            return
        }
        service.startSearch(SearchParams(from, to, days, stops, classes, change))
        startActivity(launch)
    }

    private fun refresh() {
        val on = TrainAccessibilityService.instance
        status.text = when {
            on == null -> "Screen access: OFF"
            on.running -> "Screen access: ON. Search is running. Use STOP on the floating panel any time."
            else -> "Screen access: ON. Ready."
        }
        output.text = Store.results + "\n\nProgress:\n" + Store.log
    }

    private fun label(t: String): TextView = TextView(this).apply {
        text = t
        textSize = 13f
        setPadding(0, 16, 0, 0)
    }

    private fun field(value: String, type: Int): EditText = EditText(this).apply {
        setText(value)
        inputType = type
        setSingleLine(true)
    }

    private fun makeButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }
    }
}
