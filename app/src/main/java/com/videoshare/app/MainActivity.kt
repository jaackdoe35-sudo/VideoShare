package com.videoshare.app

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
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
import androidx.media3.common.PlaybackException
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.Locale

@androidx.media3.common.util.UnstableApi
class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var controls: LinearLayout
    private lateinit var status: TextView
    private lateinit var presentButton: Button
    private lateinit var audioButton: Button
    private lateinit var repeatButton: Button
    private lateinit var shuffleButton: Button
    private lateinit var batteryButton: Button
    private lateinit var callStyleButton: Button
    private lateinit var callOverlay: LinearLayout
    private lateinit var callTimer: TextView
    private lateinit var overlayMuteButton: TextView
    private lateinit var prefs: SharedPreferences
    private lateinit var player: ExoPlayer

    private val playlist = mutableListOf<MediaItem>()
    private val library = mutableListOf<String>()
    private val handler = Handler(Looper.getMainLooper())

    private var presenting = false
    private var muted = false
    private var repeatMode = Player.REPEAT_MODE_ALL
    private var shuffle = false
    private var batteryMode = false
    private var callStyle = true
    private var aspectMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    private var presentationStartedAt = 0L

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (presenting) {
                val elapsed = ((System.currentTimeMillis() - presentationStartedAt) / 1000L)
                    .coerceAtLeast(0L)
                callTimer.text = String.format(
                    Locale.ROOT,
                    "%02d:%02d",
                    elapsed / 60L,
                    elapsed % 60L
                )
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("videoshare", MODE_PRIVATE)
        callStyle = prefs.getBoolean("call_style", true)
        repeatMode = when (prefs.getInt("repeat_mode", Player.REPEAT_MODE_ALL)) {
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        shuffle = prefs.getBoolean("shuffle", false)

        player = ExoPlayer.Builder(this).build().apply {
            repeatMode = this@MainActivity.repeatMode
            shuffleModeEnabled = this@MainActivity.shuffle
        }

        buildUi()
        attachPlayerListeners()
        restoreLibrary()
        restoreLastPlaylist()
    }

    private fun attachPlayerListeners() {
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                stopPresentation()
                status.text = "Could not play this video. Choose another file."
                Toast.makeText(
                    this@MainActivity,
                    "Video playback failed. Choose another file.",
                    Toast.LENGTH_LONG
                ).show()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> status.text = "Preparing video..."
                    Player.STATE_READY -> status.text = playlistSummary()
                    Player.STATE_ENDED -> {
                        if (presenting) {
                            stopPresentation()
                            status.text = "Playback finished"
                        }
                    }
                }
            }
        })
    }

    private fun buildUi() {
        root = FrameLayout(this)
        setContentView(root)

        playerView = PlayerView(this).apply {
            player = this@MainActivity.player
            useController = false
            resizeMode = aspectMode
            setBackgroundColor(Color.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            isClickable = false
            isFocusable = false
        }
        root.addView(playerView, FrameLayout.LayoutParams(-1, -1))

        buildCallOverlay()

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(36, 28, 36, 28)
            setBackgroundColor(0xE6000000.toInt())
        }

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        scroll.addView(panel, android.view.ViewGroup.LayoutParams(-1, -2))

        panel.addView(TextView(this).apply {
            text = "VideoShare"
            setTextColor(Color.WHITE)
            textSize = 30f
            gravity = Gravity.CENTER
        }, marginParams(0, 0, 0, 12))

        status = TextView(this).apply {
            text = "Choose a video"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        panel.addView(status, marginParams(0, 0, 0, 16))

        panel.addView(Button(this).apply {
            text = "Choose video(s)"
            setOnClickListener { chooseVideo() }
        }, marginParams(0, 0, 0, 8))

        presentButton = Button(this).apply {
            text = "Present"
            setOnClickListener {
                if (presenting) stopPresentation() else startPresentation()
            }
        }
        panel.addView(presentButton, marginParams(0, 0, 0, 8))

        audioButton = Button(this).apply {
            text = "Mute video audio"
            setOnClickListener { toggleMute() }
        }
        panel.addView(audioButton, marginParams(0, 0, 0, 8))

        repeatButton = Button(this).apply {
            text = repeatLabel()
            setOnClickListener { cycleRepeat() }
        }
        panel.addView(repeatButton, marginParams(0, 0, 0, 8))

        shuffleButton = Button(this).apply {
            text = shuffleLabel()
            setOnClickListener {
                shuffle = !shuffle
                player.shuffleModeEnabled = shuffle
                prefs.edit().putBoolean("shuffle", shuffle).apply()
                text = shuffleLabel()
            }
        }
        panel.addView(shuffleButton, marginParams(0, 0, 0, 8))

        batteryButton = Button(this).apply {
            text = "Battery-conscious: Off"
            setOnClickListener {
                batteryMode = !batteryMode
                text = if (batteryMode) "Battery-conscious: On" else "Battery-conscious: Off"
                if (presenting) applyBrightnessMode()
            }
        }
        panel.addView(batteryButton, marginParams(0, 0, 0, 8))

        callStyleButton = Button(this).apply {
            text = if (callStyle) "Call-style Preview: On" else "Call-style Preview: Off"
            setOnClickListener {
                callStyle = !callStyle
                prefs.edit().putBoolean("call_style", callStyle).apply()
                text = if (callStyle) "Call-style Preview: On" else "Call-style Preview: Off"
                if (presenting) {
                    callOverlay.visibility = if (callStyle) View.VISIBLE else View.GONE
                }
            }
        }
        panel.addView(callStyleButton, marginParams(0, 0, 0, 8))

        panel.addView(Button(this).apply {
            text = "Library"
            setOnClickListener { showLibrary() }
        }, marginParams(0, 0, 0, 8))

        panel.addView(Button(this).apply {
            text = "Aspect: Fit"
            setOnClickListener {
                aspectMode = when (aspectMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT ->
                        AspectRatioFrameLayout.RESIZE_MODE_FILL
                    AspectRatioFrameLayout.RESIZE_MODE_FILL ->
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                playerView.resizeMode = aspectMode
                text = aspectLabel()
            }
        }, marginParams(0, 0, 0, 8))

        controls.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))
    }

    private fun buildCallOverlay() {
        callOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 18, 20, 20)
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val identity = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        identity.addView(TextView(this).apply {
            text = "VideoShare"
            setTextColor(Color.WHITE)
            textSize = 17f
        })
        identity.addView(TextView(this).apply {
            text = "Local video preview"
            setTextColor(0xDDFFFFFF.toInt())
            textSize = 12f
        })
        top.addView(identity, LinearLayout.LayoutParams(0, -2, 1f))

        top.addView(TextView(this).apply {
            text = "  PREVIEW  "
            setTextColor(Color.WHITE)
            textSize = 11f
            gravity = Gravity.CENTER
            background = roundedBackground(0xB3000000.toInt(), 18f)
            setPadding(2, 7, 2, 7)
        }, LinearLayout.LayoutParams(-2, -2))

        top.addView(TextView(this).apply {
            text = "  •  "
            setTextColor(0xCCFFFFFF.toInt())
            textSize = 13f
        })

        callTimer = TextView(this).apply {
            text = "00:00"
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        top.addView(callTimer)
        callOverlay.addView(top, LinearLayout.LayoutParams(-1, -2))

        callOverlay.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16, 14, 16, 12)
            background = roundedBackground(0xB3000000.toInt(), 26f)
        }
        bottom.addView(TextView(this).apply {
            text = "VideoShare Preview"
            setTextColor(0xEEFFFFFF.toInt())
            textSize = 12f
            gravity = Gravity.CENTER
        })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        overlayMuteButton = callActionButton("Mute video", 0xCC222222.toInt()) {
            toggleMute()
        }
        actions.addView(overlayMuteButton)
        actions.addView(callActionButton("End preview", 0xFFE53935.toInt()) {
            stopPresentation()
        })
        bottom.addView(actions, LinearLayout.LayoutParams(-1, -2))
        callOverlay.addView(bottom, LinearLayout.LayoutParams(-1, -2))

        root.addView(callOverlay, FrameLayout.LayoutParams(-1, -1))
    }

    private fun callActionButton(
        label: String,
        color: Int,
        action: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            background = roundedBackground(color, 28f)
            setPadding(18, 13, 18, 13)
            setOnClickListener { action() }
            val params = LinearLayout.LayoutParams(0, -2, 1f)
            params.setMargins(6, 10, 6, 2)
            layoutParams = params
        }
    }

    private fun updateCallOverlay() {
        overlayMuteButton.text = if (muted) "Unmute video" else "Mute video"
    }

    private fun roundedBackground(color: Int, radius: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }
    }

    private fun marginParams(l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(l, t, r, b)
        }
    }

    private fun chooseVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "video/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        startActivityForResult(intent, PICK_VIDEO_REQUEST)
    }

    @Deprecated("Deprecated in Android API 30; retained for broad platform compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_VIDEO_REQUEST || resultCode != RESULT_OK) return

        val selectedUris = linkedSetOf<Uri>()
        data?.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                selectedUris.add(clip.getItemAt(index).uri)
            }
        }
        data?.data?.let { selectedUris.add(it) }

        if (selectedUris.isEmpty()) {
            Toast.makeText(this, "No video was selected", Toast.LENGTH_SHORT).show()
            return
        }

        val persistedUris = mutableListOf<Uri>()
        var temporaryOnlyCount = 0

        selectedUris.forEach { uri ->
            val alreadyPersisted = contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission
            }
            val isPersisted = if (alreadyPersisted) {
                true
            } else {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                    true
                } catch (_: Exception) {
                    false
                }
            }

            if (isPersisted) {
                persistedUris.add(uri)
            } else {
                temporaryOnlyCount++
            }
        }

        addToLibrary(persistedUris)
        setPlaylist(
            selectedUris.map { it.toString() },
            persist = temporaryOnlyCount == 0
        )

        if (temporaryOnlyCount > 0) {
            Toast.makeText(
                this,
                "$temporaryOnlyCount selection(s) could not be saved for later use.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun addToLibrary(uris: List<Uri>) {
        var changed = false
        uris.forEach { uri ->
            val raw = uri.toString()
            if (!library.contains(raw)) {
                library.add(raw)
                changed = true
            }
        }
        if (changed) saveLibrary()
    }

    private fun setPlaylist(uris: List<String>, persist: Boolean = true) {
        if (uris.isEmpty()) return

        playlist.clear()
        playlist.addAll(uris.map { MediaItem.fromUri(Uri.parse(it)) })

        player.setMediaItems(playlist)
        player.repeatMode = repeatMode
        player.shuffleModeEnabled = shuffle
        player.prepare()

        status.text = playlistSummary()
        val editor = prefs.edit()
        if (persist) {
            editor.putString("last_playlist", uris.joinToString("\n"))
        } else {
            editor.remove("last_playlist")
        }
        editor.apply()
    }

    private fun playlistSummary(): String {
        return when (playlist.size) {
            0 -> "Choose a video"
            1 -> "1 video selected"
            else -> playlist.size.toString() + " videos selected"
        }
    }

    private fun repeatLabel(): String {
        return when (repeatMode) {
            Player.REPEAT_MODE_ONE -> "Repeat: One"
            Player.REPEAT_MODE_OFF -> "Repeat: Off"
            else -> "Repeat: All"
        }
    }

    private fun shuffleLabel(): String {
        return if (shuffle) "Shuffle: On" else "Shuffle: Off"
    }

    private fun aspectLabel(): String {
        return when (aspectMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Aspect: Stretch"
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Aspect: Crop"
            else -> "Aspect: Fit"
        }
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
        if (player.mediaItemCount == 0) {
            Toast.makeText(this, "Choose a video first", Toast.LENGTH_SHORT).show()
            return
        }

        presenting = true
        presentationStartedAt = System.currentTimeMillis()
        controls.visibility = View.GONE
        callOverlay.visibility = if (callStyle) View.VISIBLE else View.GONE
        playerView.useController = false
        playerView.keepScreenOn = true
        player.playWhenReady = true
        player.play()
        applyBrightnessMode()
        setImmersive()

        handler.removeCallbacks(timerRunnable)
        callTimer.text = "00:00"
        handler.post(timerRunnable)
    }

    private fun stopPresentation() {
        presenting = false
        player.pause()
        controls.visibility = View.VISIBLE
        callOverlay.visibility = View.GONE
        playerView.keepScreenOn = false
        handler.removeCallbacks(timerRunnable)
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        clearImmersive()
    }

    private fun toggleMute() {
        muted = !muted
        player.volume = if (muted) 0f else 1f
        audioButton.text = if (muted) "Unmute video audio" else "Mute video audio"
        updateCallOverlay()
    }

    private fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        player.repeatMode = repeatMode
        prefs.edit().putInt("repeat_mode", repeatMode).apply()
        repeatButton.text = repeatLabel()
    }

    private fun applyBrightnessMode() {
        window.attributes = window.attributes.apply {
            screenBrightness = if (batteryMode) {
                0.35f
            } else {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun setImmersive() {
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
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

    private fun displayName(rawUri: String): String {
        val uri = Uri.parse(rawUri)
        val queriedName = try {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (column >= 0) cursor.getString(column) else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }

        return queriedName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: uri.toString()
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
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        outer.addView(search)
        outer.addView(list)

        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Video Library")
            .setView(outer)
            .setNegativeButton("Close", null)
            .create()

        fun refresh(query: String) {
            list.removeAllViews()
            val entries = library
                .map { raw -> raw to displayName(raw) }
                .filter { (_, name) -> name.contains(query, ignoreCase = true) }
                .sortedBy { (_, name) -> name.lowercase(Locale.ROOT) }

            if (entries.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "No matching videos"
                    setPadding(8, 18, 8, 18)
                })
                return
            }

            entries.forEach { (raw, name) ->
                list.addView(Button(this).apply {
                    text = name
                    setOnClickListener {
                        setPlaylist(listOf(raw))
                        dialog.dismiss()
                    }
                })
            }
        }

        search.addTextChangedListener(SimpleTextWatcher { refresh(it) })
        refresh("")
        dialog.show()
    }

    override fun onDestroy() {
        if (presenting) stopPresentation()
        handler.removeCallbacks(timerRunnable)
        player.release()
        super.onDestroy()
    }

    private class SimpleTextWatcher(
        private val callback: (String) -> Unit
    ) : android.text.TextWatcher {
        override fun beforeTextChanged(
            s: CharSequence?,
            start: Int,
            count: Int,
            after: Int
        ) = Unit

        override fun onTextChanged(
            s: CharSequence?,
            start: Int,
            before: Int,
            count: Int
        ) {
            callback(s?.toString().orEmpty())
        }

        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }

    companion object {
        private const val PICK_VIDEO_REQUEST = 100
    }
}
