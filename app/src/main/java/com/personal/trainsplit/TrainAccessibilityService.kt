package com.personal.trainsplit

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class TrainAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: TrainAccessibilityService? = null
    }

    @Volatile
    var stopRequested = false

    private var windowManager: WindowManager? = null
    private var panel: View? = null
    private var nodeCount = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        showPanel()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Nothing yet. Later versions will react to screen changes here.
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        removePanel()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removePanel()
        instance = null
        super.onDestroy()
    }

    fun turnOff() {
        stopRequested = true
        removePanel()
        disableSelf()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun removePanel() {
        try {
            val p = panel
            if (p != null) windowManager?.removeView(p)
        } catch (e: Exception) {
            // already gone
        }
        panel = null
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

        box.addView(makePanelButton("READ SCREEN", "#1A73E8") { readScreen() })
        box.addView(makePanelButton("STOP", "#F9AB00") {
            stopRequested = true
            toast("Stopped")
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
}
