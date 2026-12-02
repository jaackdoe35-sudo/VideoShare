package com.videoshare.app

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.content.res.Configuration
import android.util.Rational
import android.os.Handler
import android.os.Looper
import android.os.IBinder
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
    private lateinit var callStyleButton: Button
    private lateinit var callOverlay: LinearLayout
    private lateinit var callTimer: TextView
    private lateinit var prefs: SharedPreferences
    private lateinit var player: ExoPlayer
    private var serviceBound = false
    private var serviceReady = false
    private var pendingPlaylist: List<String>? = null
    private val playlist = mutableListOf<MediaItem>()
    private val library = mutableListOf<String>()
    private val handler = Handler(Looper.getMainLooper())
    private var presenting = false
    private var muted = false
    private var repeatMode = Player.REPEAT_MODE_ALL
    private var shuffle = false
    private var locked = false
    private var batteryMode = false
    private var callStyle = true
    // Crop the video to fill the available screen area without letterboxing.
    private var aspectMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    private var presentationStartedAt = 0L

    private val playbackConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val playbackBinder = service as? PlaybackService.PlaybackBinder ?: return
            player = playbackBinder.getPlayer()
            serviceReady = true
            playerView.player = player
            player.repeatMode = repeatMode
            player.shuffleModeEnabled = shuffle
            player.volume = if (muted) 0f else 1f
            presentButton.isEnabled = true
            val pending = pendingPlaylist
            if (pending != null) {
                pendingPlaylist = null
                setPlaylist(pending)
            } else {
                restoreLastPlaylist()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceReady = false
        }
    }

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (presenting) {
                val elapsed = ((System.currentTimeMillis() - presentationStartedAt) / 1000L).coerceAtLeast(0L)
                val minutes = elapsed / 60L
                val seconds = elapsed % 60L
                callTimer.text = String.format("%02d:%02d", minutes, seconds)
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("videoshare", MODE_PRIVATE)
        callStyle = prefs.getBoolean("call_style", true)
        buildUi()
        restoreLibrary()
        presentButton.isEnabled = false
        serviceBound = bindService(Intent(this, PlaybackService::class.java), playbackConnection, BIND_AUTO_CREATE)
    }

    private fun buildUi() {
        root = FrameLayout(this)
        setContentView(root)

        playerView = PlayerView(this).apply {
            player = null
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
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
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
            text = "Choose video"
            setOnClickListener { chooseVideo() }
        }, marginParams(0, 0, 0, 8))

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
            setOnClickListener {
                shuffle = !shuffle
                if (serviceReady) player.shuffleModeEnabled = shuffle
                text = if (shuffle) "Shuffle: On" else "Shuffle: Off"
            }
        }
        panel.addView(shuffleButton, marginParams(0, 0, 0, 8))

        lockButton = Button(this).apply {
            text = "Presentation Lock: Off"
            setOnClickListener {
                locked = !locked
                text = if (locked) "Presentation Lock: On" else "Presentation Lock: Off"
            }
        }
        panel.addView(lockButton, marginParams(0, 0, 0, 8))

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
                // Presentation mode must show only the video; the preview overlay is intentionally suppressed.
            }
        }
        panel.addView(callStyleButton, marginParams(0, 0, 0, 8))

        panel.addView(Button(this).apply {
            text = "Library"
            setOnClickListener { showLibrary() }
        }, marginParams(0, 0, 0, 8))

        panel.addView(Button(this).apply {
            text = "Aspect: Crop"
            setOnClickListener {
                aspectMode = when (aspectMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                playerView.resizeMode = aspectMode
                text = when (aspectMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Aspect: Stretch"
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Aspect: Crop"
                    else -> "Aspect: Fit"
                }
            }
        }, marginParams(0, 0, 0, 8))

        controls.addView(scroll, LinearLayout.LayoutParams(-1, -2))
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
        val connection = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        connection.addView(TextView(this).apply {
            text = "●"
            setTextColor(Color.rgb(76, 220, 110))
            textSize = 11f
        })
        connection.addView(TextView(this).apply {
            text = " Connected"
            setTextColor(0xDDFFFFFF.toInt())
            textSize = 12f
        })
        identity.addView(connection)
        top.addView(identity, LinearLayout.LayoutParams(0, -2, 1f))

        val livePill = TextView(this).apply {
            text = "  LIVE  "
            setTextColor(Color.WHITE)
            textSize = 11f
            gravity = Gravity.CENTER
            background = roundedBackground(0xB3000000.toInt(), 18f)
            setPadding(2, 7, 2, 7)
        }
        top.addView(livePill, LinearLayout.LayoutParams(-2, -2))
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

        val spacer = View(this)
        callOverlay.addView(spacer, LinearLayout.LayoutParams(1, 0, 1f))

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
        actions.addView(callActionButton(if (muted) "Mic off" else "Mic", 0xCC222222.toInt()) { toggleMute(); updateCallOverlay() })
        actions.addView(callActionButton("Speaker", 0xCC222222.toInt()) { })
        actions.addView(callActionButton("End", 0xFFE53935.toInt()) { stopPresentation() })
        bottom.addView(actions, LinearLayout.LayoutParams(-1, -2))
        callOverlay.addView(bottom, LinearLayout.LayoutParams(-1, -2))

        val lp = FrameLayout.LayoutParams(-1, -1)
        root.addView(callOverlay, lp)
    }

    private fun callActionButton(label: String, color: Int, action: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            background = roundedBackground(color, 28f)
            setPadding(22, 13, 22, 13)
            setOnClickListener { action() }
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.setMargins(6, 10, 6, 2)
            layoutParams = lp
        }
    }

    private fun updateCallOverlay() {
        if (callOverlay.childCount > 1) {
            val bottom = callOverlay.getChildAt(callOverlay.childCount - 1) as? LinearLayout ?: return
            val actions = bottom.getChildAt(1) as? LinearLayout ?: return
            val mic = actions.getChildAt(0) as? TextView ?: return
            mic.text = if (muted) "Mic off" else "Mic"
        }
    }

    private fun roundedBackground(color: Int, radius: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }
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
        if (!serviceReady) {
            pendingPlaylist = uris.toList()
            status.text = if (uris.size == 1) "1 video selected" else "${uris.size} videos selected"
            return
        }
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
        if (!serviceReady) {
            Toast.makeText(this, "Playback is still starting", Toast.LENGTH_SHORT).show()
            return
        }
        if (playlist.isEmpty()) {
            Toast.makeText(this, "Choose a video first", Toast.LENGTH_SHORT).show()
            return
        }
        startForegroundService(Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_START))
        presenting = true
        presentationStartedAt = System.currentTimeMillis()
        controls.visibility = View.GONE
        callOverlay.visibility = View.GONE
        playerView.useController = false
        player.playWhenReady = true
        player.play()
        applyBrightnessMode()
        setImmersive()
        handler.post(timerRunnable)
        updatePictureInPictureParams()
    }

    private fun stopPresentation() {
        startService(Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_STOP))
        presenting = false
        player.pause()
        controls.visibility = View.VISIBLE
        callOverlay.visibility = View.GONE
        handler.removeCallbacks(timerRunnable)
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        clearImmersive()
        updatePictureInPictureParams()
    }

    /**
     * Keep the video visible in a system-managed floating window when the user
     * leaves VideoShare to open WhatsApp. No overlay permission or accessibility
     * service is needed. The user must share the whole screen in WhatsApp if they
     * want the PiP window itself included in the shared capture.
     */
    private fun supportsPictureInPicture(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun updatePictureInPictureParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !supportsPictureInPicture()) return
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(presenting)
        }
        setPictureInPictureParams(builder.build())
    }

    @Suppress("DEPRECATION")
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 8–11 do not support the automatic PiP entry flag.
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S &&
            presenting && supportsPictureInPicture()) {
            enterPictureInPictureMode(PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build())
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            controls.visibility = View.GONE
            callOverlay.visibility = View.GONE
        } else if (presenting) {
            controls.visibility = View.GONE
            callOverlay.visibility = View.GONE
            setImmersive()
        } else {
            controls.visibility = View.VISIBLE
            callOverlay.visibility = View.GONE
        }
    }

    private fun toggleMute() {
        if (!serviceReady) return
        muted = !muted
        player.volume = if (muted) 0f else 1f
        audioButton.text = if (muted) "Unmute" else "Mute"
        updateCallOverlay()
    }

    private fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        if (serviceReady) player.repeatMode = repeatMode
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
                list.addView(Button(this).apply {
                    text = Uri.parse(raw).lastPathSegment.orEmpty()
                    setOnClickListener { setPlaylist(listOf(raw)) }
                })
            }
        }
        search.addTextChangedListener(SimpleTextWatcher { refresh(it) })
        refresh("")
        android.app.AlertDialog.Builder(this)
            .setTitle("Video Library")
            .setView(outer)
            .setNegativeButton("Close", null)
            .show()
    }

    override fun onPause() {
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(timerRunnable)
        if (serviceBound) {
            unbindService(playbackConnection)
            serviceBound = false
        }
        super.onDestroy()
    }

    private class SimpleTextWatcher(private val callback: (String) -> Unit) : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { callback(s?.toString().orEmpty()) }
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }
}
