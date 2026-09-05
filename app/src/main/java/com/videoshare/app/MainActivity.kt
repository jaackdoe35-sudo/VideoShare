package com.videoshare.app

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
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
    private lateinit var playButton: Button
    private lateinit var prefs: SharedPreferences
    private lateinit var player: ExoPlayer
    private val handler = Handler(Looper.getMainLooper())
    private var selectedUri: Uri? = null
    private var presenting = false
    private var pausedByLifecycle = false
    private var presentationLock = false
    private var playlist: List<Uri> = emptyList()
    private var playlistIndex = 0
    private val pickVideo = 1001
    private val pickPlaylist = 1002
    private val prefUri = "selected_video_uri"
    private val prefPlaylist = "playlist_uris"
    private val prefResizeMode = "resize_mode"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("videoshare", MODE_PRIVATE)
        buildUi()
        player = ExoPlayer.Builder(this).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    presenting = false
                    showControls("Playback error — choose another video")
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        playButton.isEnabled = true
                        updateStatus("Ready — Present Video to share")
                    }
                }
            })
        }
        playerView.player = player
        playerView.useController = false
        restoreLastVideo()
    }

    private fun buildUi() {
        root = FrameLayout(this)
        playerView = PlayerView(this).apply {
            useController = false
            setBackgroundColor(android.graphics.Color.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setOnClickListener {
                if (!presenting && !presentationLock) showControls(status.text.toString())
            }
        }
        root.addView(playerView, FrameLayout.LayoutParams(-1, -1))

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(44, 36, 44, 36)
            setBackgroundColor(0xDD000000.toInt())
        }
        val title = TextView(this).apply {
            text = "VideoShare"
            setTextColor(android.graphics.Color.WHITE)
            textSize = 28f
            gravity = android.view.Gravity.CENTER
        }
        controls.addView(title)
        status = TextView(this).apply {
            text = "Choose a video"
            setTextColor(0xFFE5E5E5.toInt())
            textSize = 15f
            gravity = android.view.Gravity.CENTER
            setPadding(0, 12, 0, 20)
        }
        controls.addView(status)

        val select = Button(this).apply {
            text = "CHOOSE VIDEO"
            setOnClickListener { chooseVideo() }
        }
        controls.addView(select)

        val playlistButton = Button(this).apply {
            text = "CHOOSE PLAYLIST"
            setOnClickListener { choosePlaylist() }
        }
        controls.addView(playlistButton)

        playButton = Button(this).apply {
            text = "PRESENT VIDEO"
            isEnabled = false
            setOnClickListener { startPresentation() }
        }
        controls.addView(playButton)

        val fit = Button(this).apply {
            text = "FIT VIDEO"
            setOnClickListener { setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
        }
        val fill = Button(this).apply {
            text = "FILL SCREEN"
            setOnClickListener { setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM) }
        }
        val stretch = Button(this).apply {
            text = "STRETCH"
            setOnClickListener { setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL) }
        }
        controls.addView(fit)
        controls.addView(fill)
        controls.addView(stretch)

        val lock = Button(this).apply {
            text = "PRESENTATION LOCK"
            setOnClickListener {
                presentationLock = !presentationLock
                text = if (presentationLock) "UNLOCK PRESENTATION" else "PRESENTATION LOCK"
                updateStatus(if (presentationLock) "Presentation lock enabled" else "Presentation unlocked")
            }
        }
        controls.addView(lock)

        root.addView(controls, FrameLayout.LayoutParams(-1, -2).apply {
            gravity = android.view.Gravity.CENTER
            leftMargin = 28
            rightMargin = 28
        })
        setContentView(root)
        setImmersive()
        setResizeMode(prefs.getInt(prefResizeMode, AspectRatioFrameLayout.RESIZE_MODE_FIT))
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

    @Deprecated("Uses platform activity result for dependency-light compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        if (requestCode == pickVideo) {
            val uri = data.data ?: return
            persistUriPermission(data, uri)
            selectedUri = uri
            playlist = listOf(uri)
            playlistIndex = 0
            prefs.edit().putString(prefUri, uri.toString()).putString(prefPlaylist, uri.toString()).apply()
            preparePlaylist()
            showControls("Video selected")
        } else if (requestCode == pickPlaylist) {
            val uris = mutableListOf<Uri>()
            data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris += clip.getItemAt(i).uri }
            data.data?.let { if (uris.isEmpty()) uris += it }
            if (uris.isEmpty()) return
            uris.forEach { persistUriPermission(data, it) }
            playlist = uris
            playlistIndex = 0
            selectedUri = uris.first()
            prefs.edit().putString(prefPlaylist, uris.joinToString("|") { it.toString() }).putString(prefUri, uris.first().toString()).apply()
            preparePlaylist()
            showControls("${uris.size} videos selected")
        }
    }

    private fun persistUriPermission(data: Intent, uri: Uri) {
        try {
            val flags = data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
            if (flags != 0) contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) { }
    }

    private fun restoreLastVideo() {
        val raw = prefs.getString(prefPlaylist, null) ?: return
        val uris = raw.split("|").filter { it.isNotBlank() }.map { Uri.parse(it) }
        if (uris.isEmpty()) return
        playlist = uris
        selectedUri = uris.first()
        preparePlaylist()
    }

    private fun preparePlaylist() {
        player.clearMediaItems()
        playlist.forEach { player.addMediaItem(MediaItem.fromUri(it)) }
        player.repeatMode = if (playlist.size > 1) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_ONE
        player.prepare()
        player.playWhenReady = true
    }

    private fun startPresentation() {
        if (selectedUri == null || playlist.isEmpty()) return
        presenting = true
        controls.visibility = View.GONE
        playerView.useController = false
        player.playWhenReady = true
        player.play()
        setImmersive()
    }

    private fun showControls(message: String) {
        if (presenting) return
        controls.visibility = View.VISIBLE
        updateStatus(message)
        setImmersive()
    }

    private fun setResizeMode(mode: Int) {
        playerView.resizeMode = mode
        prefs.edit().putInt(prefResizeMode, mode).apply()
    }

    private fun updateStatus(message: String) { if (::status.isInitialized) status.text = message }

    override fun onPause() {
        super.onPause()
        if (presenting && player.isPlaying) {
            player.pause()
            pausedByLifecycle = true
        }
    }

    override fun onResume() {
        super.onResume()
        setImmersive()
        if (presenting && pausedByLifecycle) {
            player.play()
            pausedByLifecycle = false
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) setImmersive()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player.release()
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
}
