package com.videoshare.app

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var controls: LinearLayout
    private lateinit var status: TextView
    private lateinit var presentButton: Button
    private lateinit var audioButton: Button
    private lateinit var repeatButton: Button
    private lateinit var shuffleButton: Button
    private lateinit var lockButton: Button
    private lateinit var batteryButton: Button
    private lateinit var prefs: SharedPreferences
    private lateinit var player: ExoPlayer
    private val playlist = mutableListOf<MediaItem>()
    private val library = mutableListOf<String>()
    private var presenting = false
    private var muted = false
    private var repeatMode = Player.REPEAT_MODE_ALL
    private var shuffle = false
    private var locked = false
    private var batteryMode = false
    private var aspectMode = AspectRatioFrameLayout.RESIZE_MODE_FIT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("videoshare", MODE_PRIVATE)
        player = ExoPlayer.Builder(this).build()
        buildUi()
        restoreLibrary()
        restoreLastPlaylist()
    }

    private fun buildUi() {
        root = FrameLayout(this)
        setContentView(root)
        playerView = PlayerView(this).apply {
            player = this@MainActivity.player
            useController = false
            resizeMode = aspectMode
            setBackgroundColor(android.graphics.Color.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            isClickable = false
            isFocusable = false
        }
        root.addView(playerView, android.widget.FrameLayout.LayoutParams(-1, -1))

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(36, 28, 36, 28)
            setBackgroundColor(0xE6000000.toInt())
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        scroll.addView(panel, ScrollView.LayoutParams(-1, -2))

        panel.addView(TextView(this).apply {
            text = "VideoShare"
            setTextColor(android.graphics.Color.WHITE)
            textSize = 30f
            gravity = Gravity.CENTER
        }, marginParams(0, 0, 0, 12))

        status = TextView(this).apply {
            text = "Choose a video"
            setTextColor(android.graphics.Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        panel.addView(status, marginParams(0, 0, 0, 16))

        val choose = Button(this).apply {
            text = "Choose video"
            setOnClickListener { chooseVideo() }
        }
        panel.addView(choose, marginParams(0, 0, 0, 8))

        presentButton = Button(this).apply {
            text = "Present"
            setOnClickListener { if (presenting) stopPresentation() else startPresentation() }
        }
        panel.addView(presentButton, marginParams(0, 0, 0, 8))

        audioButton = Button(this).apply {
            text = "Mute"
            setOnClickListener { toggleMute() }
        }
        panel.addView(audioButton, marginParams(0, 0, 0, 8))

        repeatButton = Button(this).apply {
            text = "Repeat: All"
            setOnClickListener { cycleRepeat() }
        }
        panel.addView(repeatButton, marginParams(0, 0, 0, 8))

        shuffleButton = Button(this).apply {
            text = "Shuffle: Off"
            setOnClickListener { shuffle = !shuffle; player.shuffleModeEnabled = shuffle; shuffleButton.text = if (shuffle) "Shuffle: On" else "Shuffle: Off" }
        }
        panel.addView(shuffleButton, marginParams(0, 0, 0, 8))

        lockButton = Button(this).apply {
            text = "Presentation Lock: Off"
            setOnClickListener { locked = !locked; text = if (locked) "Presentation Lock: On" else "Presentation Lock: Off" }
        }
        panel.addView(lockButton, marginParams(0, 0, 0, 8))

        batteryButton = Button(this).apply {
            text = "Battery-conscious: Off"
            setOnClickListener { batteryMode = !batteryMode; text = if (batteryMode) "Battery-conscious: On" else "Battery-conscious: Off"; if (presenting) applyBrightnessMode() }
        }
        panel.addView(batteryButton, marginParams(0, 0, 0, 8))

        val libraryButton = Button(this).apply {
            text = "Library"
            setOnClickListener { showLibrary() }
        }
        panel.addView(libraryButton, marginParams(0, 0, 0, 8))

        val aspectButton = Button(this).apply {
            text = "Aspect: Fit"
            setOnClickListener {
                aspectMode = when (aspectMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                playerView.resizeMode = aspectMode
                text = when (aspectMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Aspect: Fill"
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Aspect: Stretch"
                    else -> "Aspect: Fit"
                }
            }
        }
        panel.addView(aspectButton, marginParams(0, 0, 0, 8))

        controls.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        root.addView(controls, android.widget.FrameLayout.LayoutParams(-1, -1))
    }

    private fun marginParams(l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(-1, -2).apply { setMargins(l, t, r, b) }
    }

    private fun chooseVideo() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "video/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, 100)
    }

    @Deprecated("Deprecated in Android API 30; retained for compatibility with this simple activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 100 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        addToLibrary(uri)
        setPlaylist(listOf(uri.toString()))
    }

    private fun addToLibrary(uri: Uri) {
        val raw = uri.toString()
        if (!library.contains(raw)) library.add(raw)
        saveLibrary()
    }

    private fun setPlaylist(uris: List<String>) {
        playlist.clear()
        playlist.addAll(uris.map { MediaItem.fromUri(Uri.parse(it)) })
        player.setMediaItems(playlist)
        player.repeatMode = repeatMode
        player.shuffleModeEnabled = shuffle
        player.prepare()
        status.text = if (uris.size == 1) "1 video selected" else "${uris.size} videos selected"
        prefs.edit().putString("last_playlist", uris.joinToString("\n")).apply()
    }

    private fun restoreLibrary() {
        library.clear()
        prefs.getStringSet("library", emptySet())?.let { library.addAll(it) }
    }

    private fun saveLibrary() {
        prefs.edit().putStringSet("library", library.toSet()).apply()
    }

    private fun restoreLastPlaylist() {
        val raw = prefs.getString("last_playlist", null) ?: return
        val uris = raw.split('\n').filter { it.isNotBlank() }
        if (uris.isNotEmpty()) setPlaylist(uris)
    }

    private fun startPresentation() {
        if (playlist.isEmpty()) return
        presenting = true
        controls.visibility = View.GONE
        playerView.useController = false
        player.playWhenReady = true
        player.play()
        applyBrightnessMode()
        setImmersive()
    }

    private fun stopPresentation() {
        presenting = false
        controls.visibility = View.VISIBLE
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        clearImmersive()
    }

    private fun toggleMute() {
        muted = !muted
        player.volume = if (muted) 0f else 1f
        audioButton.text = if (muted) "Unmute" else "Mute"
    }

    private fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        player.repeatMode = repeatMode
        repeatButton.text = when (repeatMode) {
            Player.REPEAT_MODE_ONE -> "Repeat: One"
            Player.REPEAT_MODE_OFF -> "Repeat: Off"
            else -> "Repeat: All"
        }
    }

    private fun applyBrightnessMode() {
        window.attributes = window.attributes.apply {
            screenBrightness = if (batteryMode) 0.35f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    @Suppress("DEPRECATION")
    private fun setImmersive() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    @Suppress("DEPRECATION")
    private fun clearImmersive() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
    }

    private fun showLibrary() {
        if (library.isEmpty()) {
            Toast.makeText(this, "Your library is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 4)
        }
        val search = EditText(this).apply {
            hint = "Search videos"
            setSingleLine(true)
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        outer.addView(search)
        outer.addView(list)

        fun refresh(query: String) {
            list.removeAllViews()
            library.filter {
                Uri.parse(it).lastPathSegment.orEmpty().contains(query, true)
            }.forEach { raw ->
                val button = Button(this).apply {
                    text = Uri.parse(raw).lastPathSegment.orEmpty()
                    setOnClickListener { setPlaylist(listOf(raw)); (outer.parent as? android.view.ViewGroup)?.let { parent -> parent.removeView(outer) } }
                }
                list.addView(button)
            }
        }
        search.addTextChangedListener(SimpleTextWatcher { refresh(it) })
        refresh("")
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Video Library").setView(outer).setNegativeButton("Close", null).create()
        dialog.show()
    }

    override fun onPause() {
        super.onPause()
        // Do not pause presentation playback here. Android may briefly pause/focus the
        // activity while the call app or projection UI is being brought to the front.
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }

    private class SimpleTextWatcher(private val callback: (String) -> Unit) : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { callback(s?.toString().orEmpty()) }
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }
}
