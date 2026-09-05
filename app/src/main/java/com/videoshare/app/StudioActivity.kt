package com.videoshare.app

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.concurrent.thread

class StudioActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var endpoint: EditText
    private lateinit var token: EditText
    private lateinit var status: TextView
    private var voiceUri: Uri? = null
    private var imageUri: Uri? = null
    private var motionUri: Uri? = null
    private val voices = linkedMapOf<String, Uri>()

    companion object {
        private const val VOICE_SPACE = "https://resembleai-chatterbox-turbo-demo.hf.space"
        private const val MOTION_SPACE = "https://hugging-apps-wan2-2-animate-2-14b.hf.space"
    }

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
            text = "Free GPU mode: Hugging Face ZeroGPU"
            textSize = 14f
            gravity = Gravity.CENTER
        }
        root.addView(status, lp(0, 0, 0, 14))
    }

    private fun buildConnection() {
        endpoint = EditText(this).apply {
            hint = "Optional custom AI server URL"
            setSingleLine(true)
            setText(getPreferences(0).getString("endpoint", ""))
        }
        root.addView(endpoint, lp(0, 0, 0, 6))
        token = EditText(this).apply {
            hint = "Optional Hugging Face token (uses your free quota)"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(getPreferences(0).getString("hf_token", ""))
        }
        root.addView(token, lp(0, 0, 0, 6))
        root.addView(Button(this).apply {
            text = "Save GPU Settings"
            setOnClickListener {
                getPreferences(0).edit()
                    .putString("endpoint", endpoint.text.toString().trim().trimEnd('/'))
                    .putString("hf_token", token.text.toString().trim())
                    .apply()
                status.text = "Free GPU settings saved"
            }
        }, lp(0, 0, 0, 10))
        root.addView(TextView(this).apply {
            text = "Leave the server URL blank to use the free public ZeroGPU engines. A Hugging Face token lets requests use your account's free daily quota instead of the anonymous pool."
            textSize = 12f
        }, lp(0, 0, 0, 10))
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
            text = "General-purpose zero-shot voice cloning. Add any voice you have permission to use."
            textSize = 15f
        }, lp(0,0,0,10))
        body.addView(Button(this).apply { text = "Choose reference voice"; setOnClickListener { pickVoice() } }, lp(0,0,0,8))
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
        val text = EditText(this).apply { hint = "Text to speak"; minLines = 4; gravity = Gravity.TOP }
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
                voices.values.forEach { generateVoice(it, text.text.toString()) }
            }
        }, lp(0,0,0,8))
        scroll.addView(body)
        panel.addView(scroll, LinearLayout.LayoutParams(-1,-1))
    }

    private fun buildVideoPanel(panel: LinearLayout) {
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0,8,0,24) }
        body.addView(TextView(this).apply {
            text = "Wan-Animate-2 motion transfer: character image + driving/reference video."
            textSize = 15f
        }, lp(0,0,0,10))
        body.addView(Button(this).apply { text = "Choose character image"; setOnClickListener { pickImage() } }, lp(0,0,0,8))
        body.addView(Button(this).apply { text = "Choose motion/reference video"; setOnClickListener { pickMotion() } }, lp(0,0,0,8))
        body.addView(TextView(this).apply {
            text = "Wan-Animate-2 uses the selected video as the driving motion. A short, clear video of a person works best."
            textSize = 13f
        }, lp(0,0,0,8))
        val permission = CheckBox(this).apply { text = "I have permission to use the source character/media" }
        body.addView(permission, lp(0,0,0,8))
        body.addView(Button(this).apply {
            text = "Generate animation"
            setOnClickListener {
                if (!permission.isChecked) { toast("Confirm permission first"); return@setOnClickListener }
                val i = imageUri; val m = motionUri
                if (i == null || m == null) { toast("Choose both files"); return@setOnClickListener }
                generateVideo(i, m)
            }
        }, lp(0,0,0,8))
        body.addView(TextView(this).apply {
            text = "The free Wan-Animate-2 ZeroGPU Space is configured for a short 2-second, 480×384 render to keep free GPU usage practical."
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

    private fun authHeaders(): Map<String,String> {
        val t = token.text.toString().trim()
        return if (t.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $t")
    }

    private fun generateVoice(uri: Uri, text: String) {
        val custom = endpoint.text.toString().trim().trimEnd('/')
        status.text = "Generating voice on free GPU…"
        thread {
            try {
                val bytes = if (custom.isNotEmpty()) {
                    Multipart.post(custom + "/v1/voice/generate", contentResolver,
                        listOf(Multipart.Part("reference", uri, "reference.wav")), mapOf("text" to text), authHeaders()).bytes
                } else {
                    GradioSpace.generateVoice(VOICE_SPACE, contentResolver, uri, text, authHeaders())
                }
                saveResult(bytes, "voice-${UUID.randomUUID()}.wav", "audio/wav")
            } catch (e: Exception) { fail(e) }
        }
    }

    private fun generateVideo(image: Uri, motion: Uri) {
        val custom = endpoint.text.toString().trim().trimEnd('/')
        status.text = "Generating animation on free GPU…"
        thread {
            try {
                val bytes = if (custom.isNotEmpty()) {
                    Multipart.post(custom + "/v1/video/animate", contentResolver,
                        listOf(Multipart.Part("image", image, "character.jpg"), Multipart.Part("motion", motion, "motion.mp4")),
                        mapOf("mode" to "Wan-Animate-2"), authHeaders()).bytes
                } else {
                    GradioSpace.generateWanAnimate2(MOTION_SPACE, contentResolver, image, motion, authHeaders())
                }
                saveResult(bytes, "animation-${UUID.randomUUID()}.mp4", "video/mp4")
            } catch (e: Exception) { fail(e) }
        }
    }

    private fun saveResult(bytes: ByteArray, name: String, mime: String) {
        try {
            val collection = if (mime.startsWith("audio/")) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, if (mime.startsWith("audio/")) "Music/VideoShare" else "Movies/VideoShare")
            }
            val uri = contentResolver.insert(collection, values) ?: error("Could not create media file")
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Could not write media file")
            runOnUiThread {
                status.text = "Created $name"
                try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                catch (_: Exception) { toast("Created $name") }
            }
        } catch (e: Exception) { fail(e) }
    }

    private fun fail(e: Exception) = runOnUiThread { status.text = "Generation failed: ${e.message ?: "unknown error"}" }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun lp(l:Int,t:Int,r:Int,b:Int,w:Float=0f): LinearLayout.LayoutParams = if (w==0f) LinearLayout.LayoutParams(-1,-2).apply{setMargins(l,t,r,b)} else LinearLayout.LayoutParams(0,-2,w).apply{setMargins(l,t,r,b)}

    private class FrameLayoutCompat(context: android.content.Context) : FrameLayout(context) {
        fun show(view: android.view.View) { removeAllViews(); addView(view, LayoutParams(-1,-1)) }
    }
}

private object GradioSpace {
    data class UploadResult(val path: String, val url: String?, val origName: String)

    fun generateVoice(space: String, resolver: android.content.ContentResolver, voice: Uri, text: String, headers: Map<String,String>): ByteArray {
        val ref = upload(space, resolver, voice, "voice-reference", headers)
        val data = JSONArray()
            .put(text)
            .put(fileData(ref))
            .put(0.8)
            .put(0)
            .put(0.0)
            .put(0.95)
            .put(1000)
            .put(1.2)
            .put(true)
        return downloadResult(space, call(space, "generate", data, headers), headers)
    }

    fun generateWanAnimate2(space: String, resolver: android.content.ContentResolver, image: Uri, motion: Uri, headers: Map<String,String>): ByteArray {
        val img = upload(space, resolver, image, "character", headers)
        val vid = upload(space, resolver, motion, "driving-video", headers)
        val data = JSONArray()
            .put(fileData(img))
            .put(fileData(vid))
            .put("a person")
            .put(2.0)
            .put(480)
            .put(384)
            .put(6)
            .put(1.0)
            .put(5.0)
            .put("")
            .put(0)
        return downloadResult(space, call(space, "animate", data, headers), headers)
    }

    private fun upload(space: String, resolver: android.content.ContentResolver, uri: Uri, label: String, headers: Map<String,String>): UploadResult {
        val boundary = "----VideoShareUpload${UUID.randomUUID()}"
        val c = URL(space.trimEnd('/') + "/gradio_api/upload").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 30000; c.readTimeout = 180000
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
        c.outputStream.use { out ->
            fun line(s: String) { out.write((s + "\r\n").toByteArray()) }
            line("--$boundary"); line("Content-Disposition: form-data; name=\"files\"; filename=\"$label\""); line("Content-Type: application/octet-stream"); line("")
            resolver.openInputStream(uri)?.use { it.copyTo(out) } ?: error("Cannot read selected file")
            line(""); line("--$boundary--")
        }
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream).use { it.readBytes() }
        if (code !in 200..299) error("Upload HTTP $code: ${String(body).take(300)}")
        val json = JSONArray(String(body))
        val first = json.opt(0)
        if (first is JSONObject) return UploadResult(first.optString("path"), first.optString("url").ifEmpty { null }, first.optString("orig_name", label))
        return UploadResult(first.toString(), null, label)
    }

    private fun fileData(upload: UploadResult): JSONObject = JSONObject().apply {
        put("path", upload.path)
        if (upload.url != null) put("url", upload.url)
        put("orig_name", upload.origName)
        put("meta", JSONObject().put("_type", "gradio.FileData"))
    }

    private fun call(space: String, apiName: String, data: JSONArray, headers: Map<String,String>): JSONArray {
        val c = URL(space.trimEnd('/') + "/gradio_api/call/" + apiName).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 30000; c.readTimeout = 60000
        c.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
        c.outputStream.use { it.write(JSONObject().put("data", data).toString().toByteArray()) }
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream).use { it.readBytes() }
        if (code !in 200..299) error("GPU request HTTP $code: ${String(body).take(500)}")
        val eventId = JSONObject(String(body)).optString("event_id")
        if (eventId.isEmpty()) error("GPU request did not return an event id")

        val poll = URL(space.trimEnd('/') + "/gradio_api/call/" + apiName + "/" + eventId).openConnection() as HttpURLConnection
        poll.connectTimeout = 30000; poll.readTimeout = 600000
        headers.forEach { (k,v) -> poll.setRequestProperty(k,v) }
        val lastData = poll.inputStream.bufferedReader().use { reader ->
            var last: String? = null
            while (true) {
                val line = reader.readLine() ?: break
                if (line.startsWith("data:")) {
                    val payload = line.removePrefix("data:").trim()
                    if (payload == "[DONE]") break
                    if (payload.startsWith("[") && payload.endsWith("]")) last = payload
                    if (payload.contains("error")) last = payload
                }
            }
            last ?: error("GPU returned no final result")
        }
        if (lastData.contains("\"error\"")) error(lastData.take(500))
        return JSONArray(lastData)
    }

    private fun downloadResult(space: String, result: JSONArray, headers: Map<String,String>): ByteArray {
        val obj = findFileObject(result) ?: error("GPU result did not contain an output file")
        val urlText = obj.optString("url").ifEmpty {
            val path = obj.optString("path")
            if (path.startsWith("http")) path else space.trimEnd('/') + "/file=" + path.removePrefix("/")
        }
        val c = URL(urlText).openConnection() as HttpURLConnection
        c.connectTimeout = 30000; c.readTimeout = 300000
        headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
        val code = c.responseCode
        val bytes = (if (code in 200..299) c.inputStream else c.errorStream).use { it.readBytes() }
        if (code !in 200..299) error("Output download HTTP $code: ${String(bytes).take(300)}")
        return bytes
    }

    private fun findFileObject(value: Any): JSONObject? {
        if (value is JSONObject) {
            if (value.has("path") || value.has("url")) return value
            val keys = value.keys()
            while (keys.hasNext()) findFileObject(value.opt(keys.next()))?.let { return it }
        } else if (value is JSONArray) {
            for (i in 0 until value.length()) findFileObject(value.opt(i))?.let { return it }
        }
        return null
    }
}

private object Multipart {
    data class Part(val name:String,val uri:Uri,val filename:String)
    data class Result(val bytes:ByteArray)
    fun post(urlString:String,resolver:android.content.ContentResolver,parts:List<Part>,fields:Map<String,String>,headers:Map<String,String> = emptyMap()):Result {
        val boundary="----VideoShare${UUID.randomUUID()}"
        val c=URL(urlString).openConnection() as HttpURLConnection
        c.requestMethod="POST"; c.doOutput=true; c.connectTimeout=30000; c.readTimeout=600000
        c.setRequestProperty("Content-Type","multipart/form-data; boundary=$boundary")
        headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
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