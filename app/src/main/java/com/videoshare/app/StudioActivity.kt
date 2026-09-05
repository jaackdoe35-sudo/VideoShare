package com.videoshare.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.concurrent.thread

class StudioActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var endpoint: EditText
    private lateinit var status: TextView
    private var voiceUri: Uri? = null
    private var imageUri: Uri? = null
    private var motionUri: Uri? = null
    private val voices = linkedMapOf<String, Uri>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 24, 28, 24)
        }
        setContentView(root)
        buildHeader()
        buildConnection()
        buildTabs()
    }

    private fun buildHeader() {
        root.addView(TextView(this).apply {
            text = "VideoShare Studio"
            textSize = 28f
            gravity = Gravity.CENTER
        }, lp(0, 0, 0, 14))
        status = TextView(this).apply {
            text = "Voice cloning + motion animation"
            textSize = 14f
            gravity = Gravity.CENTER
        }
        root.addView(status, lp(0, 0, 0, 14))
    }

    private fun buildConnection() {
        endpoint = EditText(this).apply {
            hint = "AI server URL (e.g. https://your-space.hf.space)"
            setSingleLine(true)
            setText(getPreferences(0).getString("endpoint", ""))
        }
        root.addView(endpoint, lp(0, 0, 0, 8))
        root.addView(Button(this).apply {
            text = "Save AI Server"
            setOnClickListener {
                getPreferences(0).edit().putString("endpoint", endpoint.text.toString().trim().trimEnd('/')).apply()
                status.text = "Server address saved"
            }
        }, lp(0, 0, 0, 12))
    }

    private fun buildTabs() {
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val content = FrameLayoutCompat(this)
        val voice = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val video = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buildVoicePanel(voice)
        buildVideoPanel(video)
        content.show(voice)
        tabs.addView(Button(this).apply { text = "Voice Studio"; setOnClickListener { content.show(voice) } }, lp(0,0,8,8,1f))
        tabs.addView(Button(this).apply { text = "Motion Studio"; setOnClickListener { content.show(video) } }, lp(8,0,0,8,1f))
        root.addView(tabs, lp(0,0,0,4))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun buildVoicePanel(panel: LinearLayout) {
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 8, 0, 24) }
        body.addView(TextView(this).apply {
            text = "Add any voice you have permission to use. The app is not tied to one speaker."
            textSize = 15f
        }, lp(0,0,0,10))
        body.addView(Button(this).apply {
            text = "Choose reference voice"
            setOnClickListener { pickVoice() }
        }, lp(0,0,0,8))
        val name = EditText(this).apply { hint = "Voice profile name"; setSingleLine(true) }
        body.addView(name, lp(0,0,0,8))
        body.addView(Button(this).apply {
            text = "Save voice profile"
            setOnClickListener {
                val uri = voiceUri
                val n = name.text.toString().trim().ifEmpty { "Voice ${voices.size + 1}" }
                if (uri == null) toast("Choose a reference voice first") else { voices[n] = uri; name.setText(""); toast("Saved $n") }
            }
        }, lp(0,0,0,8))
        val text = EditText(this).apply {
            hint = "Text to speak"
            minLines = 4
            gravity = Gravity.TOP
        }
        body.addView(text, lp(0,0,0,8))
        val permission = CheckBox(this).apply { text = "I have permission to clone the selected voice" }
        body.addView(permission, lp(0,0,0,8))
        body.addView(Button(this).apply {
            text = "Generate selected voice"
            setOnClickListener {
                val uri = voiceUri
                if (!permission.isChecked) { toast("Confirm permission first"); return@setOnClickListener }
                if (uri == null || text.text.isBlank()) { toast("Choose a voice and enter text"); return@setOnClickListener }
                generateVoice(uri, text.text.toString())
            }
        }, lp(0,0,0,8))
        body.addView(Button(this).apply {
            text = "Test every saved voice"
            setOnClickListener {
                if (!permission.isChecked) { toast("Confirm permission first"); return@setOnClickListener }
                if (voices.isEmpty() || text.text.isBlank()) { toast("Save at least one voice and enter text"); return@setOnClickListener }
                voices.entries.forEach { (n, u) -> generateVoice(u, "[$n] ${text.text}") }
            }
        }, lp(0,0,0,8))
        scroll.addView(body)
        panel.addView(scroll, LinearLayout.LayoutParams(-1,-1))
    }

    private fun buildVideoPanel(panel: LinearLayout) {
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0,8,0,24) }
        body.addView(TextView(this).apply {
            text = "Motion transfer: character image + reference performance video."
            textSize = 15f
        }, lp(0,0,0,10))
        body.addView(Button(this).apply { text = "Choose character image"; setOnClickListener { pickImage() } }, lp(0,0,0,8))
        body.addView(Button(this).apply { text = "Choose motion/reference video"; setOnClickListener { pickMotion() } }, lp(0,0,0,8))
        val mode = Spinner(this)
        mode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, arrayOf("Automatic", "Face / head", "Upper body", "Full body + hands"))
        body.addView(mode, lp(0,0,0,8))
        val permission = CheckBox(this).apply { text = "I have permission to use the source character/media" }
        body.addView(permission, lp(0,0,0,8))
        body.addView(Button(this).apply {
            text = "Generate animation"
            setOnClickListener {
                if (!permission.isChecked) { toast("Confirm permission first"); return@setOnClickListener }
                val i = imageUri; val m = motionUri
                if (i == null || m == null) { toast("Choose both files"); return@setOnClickListener }
                generateVideo(i, m, mode.selectedItem.toString())
            }
        }, lp(0,0,0,8))
        body.addView(TextView(this).apply {
            text = "Recommended engine: Motion Mirror / Wan2.1-VACE for full-body motion; LivePortrait can be used for face/head animation."
            textSize = 13f
        }, lp(0,0,0,8))
        scroll.addView(body)
        panel.addView(scroll, LinearLayout.LayoutParams(-1,-1))
    }

    private fun pickVoice() = pick("audio/*", 10)
    private fun pickImage() = pick("image/*", 11)
    private fun pickMotion() = pick("video/*", 12)

    private fun pick(type: String, request: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            this.type = type
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, request)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        when (requestCode) { 10 -> voiceUri = uri; 11 -> imageUri = uri; 12 -> motionUri = uri }
        status.text = "Selected: ${uri.lastPathSegment ?: "file"}"
    }

    private fun generateVoice(uri: Uri, text: String) {
        val base = endpoint.text.toString().trim().trimEnd('/')
        if (base.isEmpty()) { toast("Save an AI server URL first"); return }
        status.text = "Generating voice…"
        thread { upload(base + "/v1/voice/generate", uri, mapOf("text" to text), "voice-${UUID.randomUUID()}.wav", "audio/wav") }
    }

    private fun generateVideo(image: Uri, motion: Uri, mode: String) {
        val base = endpoint.text.toString().trim().trimEnd('/')
        if (base.isEmpty()) { toast("Save an AI server URL first"); return }
        status.text = "Generating animation…"
        thread {
            try {
                val result = Multipart.post(base + "/v1/video/animate", contentResolver, listOf(
                    Multipart.Part("image", image, "character.jpg"),
                    Multipart.Part("motion", motion, "motion.mp4")
                ), mapOf("mode" to mode))
                saveResult(result.bytes, "animation-${UUID.randomUUID()}.mp4", "video/mp4")
            } catch (e: Exception) { fail(e) }
        }
    }

    private fun upload(url: String, uri: Uri, fields: Map<String,String>, name: String, mime: String) {
        try {
            val result = Multipart.post(url, contentResolver, listOf(Multipart.Part("reference", uri, "reference")), fields)
            saveResult(result.bytes, name, mime)
        } catch (e: Exception) { fail(e) }
    }

    private fun saveResult(bytes: ByteArray, name: String, mime: String) {
        val out = File(cacheDir, name)
        FileOutputStream(out).use { it.write(bytes) }
        runOnUiThread {
            status.text = "Created $name"
            val intent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(Uri.fromFile(out), mime); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            try { startActivity(intent) } catch (_: Exception) { toast("Created: ${out.absolutePath}") }
        }
    }

    private fun fail(e: Exception) = runOnUiThread { status.text = "Generation failed: ${e.message ?: "unknown error"}" }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun lp(l:Int,t:Int,r:Int,b:Int,w:Float=0f): LinearLayout.LayoutParams = if (w==0f) LinearLayout.LayoutParams(-1,-2).apply{setMargins(l,t,r,b)} else LinearLayout.LayoutParams(0,-2,w).apply{setMargins(l,t,r,b)}

    private class FrameLayoutCompat(context: android.content.Context) : FrameLayout(context) {
        fun show(view: android.view.View) { removeAllViews(); addView(view, LayoutParams(-1,-1)) }
    }
}

private object Multipart {
    data class Part(val name:String,val uri:Uri,val filename:String)
    data class Result(val bytes:ByteArray)
    fun post(urlString:String,resolver:android.content.ContentResolver,parts:List<Part>,fields:Map<String,String>):Result {
        val boundary="----VideoShare${UUID.randomUUID()}"
        val c=URL(urlString).openConnection() as HttpURLConnection
        c.requestMethod="POST"; c.doOutput=true; c.connectTimeout=30000; c.readTimeout=180000
        c.setRequestProperty("Content-Type","multipart/form-data; boundary=$boundary")
        c.outputStream.use { out ->
            fun line(s:String){out.write((s+"\r\n").toByteArray())}
            fields.forEach{(k,v)-> line("--$boundary"); line("Content-Disposition: form-data; name=\"$k\""); line(""); line(v)}
            parts.forEach { p ->
                line("--$boundary"); line("Content-Disposition: form-data; name=\"${p.name}\"; filename=\"${p.filename}\""); line("Content-Type: application/octet-stream"); line("")
                resolver.openInputStream(p.uri)?.use { it.copyTo(out) } ?: error("Cannot read ${p.filename}")
                line("")
            }
            line("--$boundary--")
        }
        val code=c.responseCode
        val bytes=(if(code in 200..299)c.inputStream else c.errorStream).use{it.readBytes()}
        if(code !in 200..299) error("HTTP $code: ${String(bytes).take(300)}")
        return Result(bytes)
    }
}
