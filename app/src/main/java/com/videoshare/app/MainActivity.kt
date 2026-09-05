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

    private val playlist = mutableListOf<Uri>()
    private val library = linkedSetOf<String>()
    private val favorites = linkedSetOf<String>()
    private var presenting = false
    private var presentationLock = false
    private var muted = true
    private var shuffle = false
    private var batteryMode = false
    private var normalScreenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    private val pickVideo = 1001
    private val pickPlaylist = 1002

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("videoshare", MODE_PRIVATE)
        restorePreferences()
        buildUi()
        createPlayer()
        restoreLastPlaylist()
    }

    private fun restorePreferences() {
        muted = prefs.getBoolean("muted", true)
        shuffle = prefs.getBoolean("shuffle", false)
        batteryMode = prefs.getBoolean("battery_mode", false)
        library.addAll(prefs.getStringSet("library", emptySet()) ?: emptySet())
        favorites.addAll(prefs.getStringSet("favorites", emptySet()) ?: emptySet())
    }

    private fun createPlayer() {
        player = ExoPlayer.Builder(this).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            shuffleModeEnabled = shuffle
            volume = if (muted) 0f else 1f
            setHandleAudioBecomingNoisy(true)
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        presentButton.isEnabled = playlist.isNotEmpty()
                        if (!presenting) updateStatus("Ready")
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    presenting = false
                    controls.visibility = View.VISIBLE
                    restoreBrightness()
                    updateStatus("Playback error — choose another video")
                    Toast.makeText(this@MainActivity, "This video could not be played", Toast.LENGTH_SHORT).show()
                }
            })
        }
        playerView.player = player
        playerView.useController = false
        playerView.resizeMode = prefs.getInt("resize_mode", AspectRatioFrameLayout.RESIZE_MODE_FIT)
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        playerView = PlayerView(this).apply {
            useController = false
            setBackgroundColor(android.graphics.Color.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            isClickable = false
            isFocusable = false
        }
        root.addView(playerView, FrameLayout.LayoutParams(-1, -1))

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
            setTextColor(0xFFE5E5E5.toInt())
            textSize = 15f
            gravity = Gravity.CENTER
        }
        panel.addView(status, marginParams(0, 0, 0, 16))
        panel.addView(button("CHOOSE VIDEO") { chooseVideo() }, marginParams(0, 0, 0, 8))
        panel.addView(button("CHOOSE PLAYLIST") { choosePlaylist() }, marginParams(0, 0, 0, 8))
        panel.addView(button("VIDEO LIBRARY") { showLibraryDialog() }, marginParams(0, 0, 0, 8))

        presentButton = button("PRESENT VIDEO") { startPresentation() }
        presentButton.isEnabled = false
        panel.addView(presentButton, marginParams(0, 0, 0, 8))
        panel.addView(button("FIT — SHOW FULL VIDEO") { setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT) }, marginParams(0, 0, 0, 6))
        panel.addView(button("FILL — CROP EDGES") { setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM) }, marginParams(0, 0, 0, 6))
        panel.addView(button("STRETCH — FILL WITHOUT CROP") { setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL) }, marginParams(0, 0, 0, 8))

        repeatButton = button("REPEAT: ALL") { cycleRepeatMode() }
        shuffleButton = button("SHUFFLE: OFF") {
            shuffle = !shuffle
            player.shuffleModeEnabled = shuffle
            saveSettings()
            updateModeButtons()
        }
        audioButton = button("AUDIO: MUTED") {
            muted = !muted
            player.volume = if (muted) 0f else 1f
            saveSettings()
            updateModeButtons()
        }
        batteryButton = button("BATTERY MODE: OFF") {
            batteryMode = !batteryMode
            saveSettings()
            if (presenting) applyBrightnessMode() else updateModeButtons()
            updateStatus(if (batteryMode) "Battery-conscious mode enabled" else "Normal playback")
        }
        lockButton = button("PRESENTATION LOCK: OFF") {
            presentationLock = !presentationLock
            updateModeButtons()
        }
        panel.addView(repeatButton, marginParams(0, 0, 0, 6))
        panel.addView(shuffleButton, marginParams(0, 0, 0, 6))
        panel.addView(audioButton, marginParams(0, 0, 0, 6))
        panel.addView(batteryButton, marginParams(0, 0, 0, 6))
        panel.addView(lockButton, marginParams(0, 0, 0, 10))
        panel.addView(TextView(this).apply {
            text = "Presentation mode has no player controls or touch actions. In your call app, choose screen sharing and select the VideoShare window. Android may still show its own screen-sharing indicator."
            setTextColor(0xFFBDBDBD.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
        })

        controls.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        root.addView(controls, FrameLayout.LayoutParams(-1, -2).apply {
            gravity = Gravity.CENTER
            leftMargin = 24
            rightMargin = 24
        })
        setContentView(root)
        setImmersive()
        updateModeButtons()
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun marginParams(l: Int, t: Int, r: Int, b: Int) = LinearLayout.LayoutParams(-1, -2).apply {
        setMargins(l, t, r, b)
    }

    private fun chooseVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "video/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickVideo)
    }

    private fun choosePlaylist() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "video/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickPlaylist)
    }

    @Deprecated("Uses platform activity result for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        if (requestCode == pickVideo) {
            data.data?.let { uris += it }
        } else if (requestCode == pickPlaylist) {
            data.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) uris += clip.getItemAt(i).uri
            }
            if (uris.isEmpty()) data.data?.let { uris += it }
        }
        if (uris.isNotEmpty()) acceptVideos(uris)
    }

    private fun acceptVideos(uris: List<Uri>) {
        val valid = uris.distinct().filter { hasReadAccess(it) }
        if (valid.isEmpty()) {
            Toast.makeText(this, "No accessible video was selected", Toast.LENGTH_SHORT).show()
            return
        }
        playlist.clear()
        playlist.addAll(valid)
        library.addAll(valid.map(Uri::toString))
        prefs.edit().putStringSet("last_playlist", valid.map(Uri::toString).toSet()).apply()
        saveSettings()
        preparePlaylist()
        presenting = false
        presentationLock = false
        controls.visibility = View.VISIBLE
        restoreBrightness()
        updateStatus("${valid.size} video${if (valid.size == 1) "" else "s"} selected")
        setImmersive()
    }

    private fun hasReadAccess(uri: Uri): Boolean = try {
        contentResolver.openAssetFileDescriptor(uri, "r")?.use { }
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Some document providers do not offer persistable permissions; the current grant is enough.
        }
        true
    } catch (_: Exception) {
        false
    }

    private fun preparePlaylist() {
        if (playlist.isEmpty()) return
        player.stop()
        player.clearMediaItems()
        player.setMediaItems(playlist.map { MediaItem.fromUri(it) })
        player.repeatMode = if (playlist.size > 1) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_ONE
        player.shuffleModeEnabled = shuffle
        player.prepare()
        player.playWhenReady = true
        presentButton.isEnabled = true
    }

    private fun restoreLastPlaylist() {
        val saved = prefs.getStringSet("last_playlist", emptySet()) ?: emptySet()
        val restored = saved.map(Uri::parse).filter { hasReadAccess(it) }
        if (restored.isNotEmpty()) {
            playlist.addAll(restored)
            library.addAll(restored.map(Uri::toString))
            preparePlaylist()
            updateStatus("Last playlist restored")
        }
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

    private fun setResizeMode(mode: Int) {
        playerView.resizeMode = mode
        prefs.edit().putInt("resize_mode", mode).apply()
        updateStatus("Aspect mode saved")
    }

    private fun cycleRepeatMode() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        saveSettings()
        updateModeButtons()
    }

    private fun updateModeButtons() {
        if (!::player.isInitialized) return
        repeatButton.text = "REPEAT: ${when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> "ONE"
            Player.REPEAT_MODE_OFF -> "OFF"
            else -> "ALL"
        }}"
        shuffleButton.text = "SHUFFLE: ${if (shuffle) "ON" else "OFF"}"
        audioButton.text = "AUDIO: ${if (muted) "MUTED" else "ON"}"
        batteryButton.text = "BATTERY MODE: ${if (batteryMode) "ON" else "OFF"}"
        lockButton.text = "PRESENTATION LOCK: ${if (presentationLock) "ON" else "OFF"}"
    }

    private fun showLibraryDialog() {
        val entries = library.toList()
        if (entries.isEmpty()) {
            Toast.makeText(this, "Your library is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 4)
        }
        val search = EditText(this).apply {
            hint = "Search videos"
            singleLine = true
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        outer.addView(search)
        outer.addView(list)

        fun refresh(query: String) {
            list.removeAllViews()
            entries.filter {
                Uri.parse(it).lastPathSegment.orEmpty().contains(query, true)
            }.forEach { raw ->
                val uri = Uri.parse(raw)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(button(uri.lastPathSegment ?: "Video") {
                    playlist.clear()
                    playlist.add(uri)
                    preparePlaylist()
                    updateStatus("Library video loaded")
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(button(if (favorites.contains(raw)) "★" else "☆") {
                    if (!favorites.add(raw)) favorites.remove(raw)
                    saveSettings()
                    refresh(search.text.toString())
                })
                list.addView(row)
            }
        }

        search.addTextChangedListener(SimpleTextWatcher { refresh(it) })
        refresh("")
        android.app.AlertDialog.Builder(this)
            .setTitle("Video Library")
            .setView(outer)
            .setNegativeButton("CLOSE", null)
            .show()
    }

    private fun saveSettings() {
        prefs.edit()
            .putBoolean("muted", muted)
            .putBoolean("shuffle", shuffle)
            .putBoolean("battery_mode", batteryMode)
            .putStringSet("library", library)
            .putStringSet("favorites", favorites)
            .apply()
    }

    private fun updateStatus(message: String) {
        if (::status.isInitialized) status.text = message
    }

    private fun applyBrightnessMode() {
        if (!batteryMode) {
            restoreBrightness()
            return
        }
        if (normalScreenBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
            normalScreenBrightness = window.attributes.screenBrightness
        }
        val params = window.attributes
        params.screenBrightness = 0.35f
        window.attributes = params
        updateModeButtons()
    }

    private fun restoreBrightness() {
        val params = window.attributes
        params.screenBrightness = normalScreenBrightness
        window.attributes = params
        normalScreenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }

    override fun onPause() {
        super.onPause()
        // Do not pause presentation playback here. Android may briefly pause/focus the
        // activity while the call app or projection UI is being brought to the front.
    }

    override fun onResume() {
        super.onResume()
        setImmersive()
        if (presenting) {
            player.playWhenReady = true
            if (!player.isPlaying) player.play()
            applyBrightnessMode()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) setImmersive()
    }

    override fun onBackPressed() {
        if (presenting) {
            if (presentationLock) {
                Toast.makeText(this, "Presentation Lock is on", Toast.LENGTH_SHORT).show()
                return
            }
            presenting = false
            controls.visibility = View.VISIBLE
            restoreBrightness()
            setImmersive()
            return
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        restoreBrightness()
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }

    private fun setImmersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        )
    }

    private class SimpleTextWatcher(private val callback: (String) -> Unit) : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            callback(s?.toString().orEmpty())
        }
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }
}
