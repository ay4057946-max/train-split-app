package com.personal.trainsplit

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (16 * resources.displayMetrics.density).toInt()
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
            setPadding(0, pad, 0, pad)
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

        column.addView(makeButton("2. Open ixigo") {
            val launch = packageManager.getLaunchIntentForPackage("com.ixigo.train.ixitrain")
            if (launch != null) {
                startActivity(launch)
            } else {
                Toast.makeText(this, "ixigo app not found. Open it yourself.", Toast.LENGTH_LONG).show()
            }
        })

        column.addView(makeButton("Turn everything off") {
            val service = TrainAccessibilityService.instance
            if (service != null) {
                service.turnOff()
            } else {
                Toast.makeText(this, "Already off", Toast.LENGTH_SHORT).show()
            }
            updateStatus()
        })

        column.addView(TextView(this).apply {
            textSize = 14f
            setPadding(0, pad, 0, 0)
            text = "A small floating panel appears on screen when access is on.\n" +
                "READ SCREEN: copies what is on the screen (open ixigo first).\n" +
                "STOP: stops any running search.\n" +
                "OFF: turns screen access off immediately."
        })

        setContentView(ScrollView(this).apply { addView(column) })
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        status.text = if (TrainAccessibilityService.instance != null) {
            "Screen access: ON (floating panel is showing)"
        } else {
            "Screen access: OFF"
        }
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
