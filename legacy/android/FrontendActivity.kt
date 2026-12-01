package com.videoshare.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class FrontendActivity : Activity() {
    private val bg = Color.rgb(10, 12, 18)
    private val card = Color.rgb(23, 27, 38)
    private val accent = Color.rgb(84, 142, 255)
    private val secondary = Color.rgb(34, 40, 54)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 28)
            setBackgroundColor(bg)
        }
        setContentView(root)

        root.addView(TextView(this).apply {
            text = "VideoShare"
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }, lp(0, 0, 0, 4))
        root.addView(TextView(this).apply {
            text = "Play, present and create"
            textSize = 15f
            setTextColor(0xFFB7C0D1.toInt())
        }, lp(0, 0, 0, 24))

        root.addView(section("PRESENT", "Play a video full-screen and prepare it for Android screen sharing.", "Open Video Player") {
            startActivity(Intent(this, MainActivity::class.java))
        }, lp(0, 0, 0, 14))

        root.addView(section("AI CREATION", "Create consent-based voice and motion media using your own or authorized reference files.", "Open Studio") {
            startActivity(Intent(this, StudioActivity::class.java))
        }, lp(0, 0, 0, 14))

        root.addView(TextView(this).apply {
            text = "Voice Studio  •  Motion Studio  •  Multi-speaker testing"
            textSize = 13f
            setTextColor(0xFF8F99AB.toInt())
            gravity = Gravity.CENTER
        }, lp(0, 0, 0, 16))

        root.addView(TextView(this).apply {
            text = "Tip: generated media stays separate from your presentation library until you choose to add it."
            textSize = 13f
            setTextColor(0xFF778196.toInt())
            gravity = Gravity.CENTER
        }, lp(0, 0, 0, 8))
    }

    private fun section(title: String, description: String, action: String, click: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 20)
            background = rounded(card, 22f)
            addView(TextView(this@FrontendActivity).apply {
                text = title
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF8EBCFF.toInt())
            }, lp(0, 0, 0, 6))
            addView(TextView(this@FrontendActivity).apply {
                text = description
                textSize = 15f
                setTextColor(Color.WHITE)
            }, lp(0, 0, 0, 14))
            addView(Button(this@FrontendActivity).apply {
                text = action
                setTextColor(Color.WHITE)
                background = rounded(accent, 16f)
                setOnClickListener { click() }
            }, lp(0, 0, 0, 0))
        }
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    private fun lp(l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(-1, -2).apply { setMargins(l, t, r, b) }
}
