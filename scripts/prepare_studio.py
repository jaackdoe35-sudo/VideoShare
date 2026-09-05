from pathlib import Path
import re

p = Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s = p.read_text()

# Fix the compiler collision in the voice script editor.
s = s.replace('val text = EditText(this).apply { hint = "Text to speak"; minLines = 4; gravity = Gravity.TOP }', 'val script = EditText(this).apply { hint = "Text to speak"; minLines = 4; gravity = Gravity.TOP }')
s = s.replace('body.addView(text, lp(0,0,0,8))', 'body.addView(script, lp(0,0,0,8))')
s = s.replace('text.text', 'script.text')

# Make uploads preserve the selected file name and MIME type.
old = '''val boundary = "----VideoShareUpload${UUID.randomUUID()}"\n        val c = URL(space.trimEnd('/') + "/gradio_api/upload").openConnection() as HttpURLConnection'''
new = '''val boundary = "----VideoShareUpload${UUID.randomUUID()}"\n        val uploadName = queryName(resolver, uri)\n        val uploadMime = resolver.getType(uri) ?: guessMime(uploadName)\n        val c = URL(space.trimEnd('/') + "/gradio_api/upload").openConnection() as HttpURLConnection'''
s = s.replace(old, new)
s = s.replace('filename=\\\"$label\\\"', 'filename=\\\"${escapeName(uploadName)}\\\"')
s = s.replace('line("Content-Type: application/octet-stream")', 'line("Content-Type: $uploadMime")')
s = s.replace('first.optString("orig_name", label)', 'first.optString("orig_name").ifEmpty { uploadName }')
s = s.replace('return UploadResult(first.toString(), null, label)', 'return UploadResult(first.toString(), null, uploadName)')

# Replace the simplistic result decoder with a recursive Gradio decoder that handles
# file objects as well as Chatterbox's [sample_rate, samples] audio tuple.
start = s.find('    private fun downloadResult(')
if start >= 0:
    end = s.find('    private fun upload(', start)
    if end > start:
        decoder = r'''    private fun downloadResult(space: String, result: JSONArray, headers: Map<String,String>): ByteArray {
        findFile(result)?.let { return downloadFile(space, it, headers) }
        findAudioTuple(result)?.let { return wavFromSamples(it.first, it.second) }
        error("AI result did not contain a downloadable media result")
    }

    private fun findAudioTuple(value: Any?): Pair<Int, JSONArray>? {
        if (value is JSONArray) {
            if (value.length() >= 2 && value.opt(0) is Number && value.opt(1) is JSONArray) {
                return value.optInt(0) to (value.optJSONArray(1) ?: return null)
            }
            for (i in 0 until value.length()) {
                val found = findAudioTuple(value.opt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun findFile(value: Any?): JSONObject? {
        if (value is JSONObject) {
            if (value.has("path") || value.has("url")) return value
            val keys = value.keys()
            while (keys.hasNext()) {
                val found = findFile(value.opt(keys.next()))
                if (found != null) return found
            }
        } else if (value is JSONArray) {
            for (i in 0 until value.length()) {
                val found = findFile(value.opt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun downloadFile(space: String, file: JSONObject, headers: Map<String,String>): ByteArray {
        val url = file.optString("url").takeIf { it.isNotBlank() } ?: run {
            val path = file.optString("path")
            if (path.isBlank()) error("AI returned an empty file path")
            if (path.startsWith("http")) path else space.trimEnd('/') + "/file=" + path.trimStart('/')
        }
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 30000
        c.readTimeout = 300000
        headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
        if (c.responseCode !in 200..299) error("Result download HTTP ${c.responseCode}")
        return c.inputStream.use { it.readBytes() }
    }

    private fun wavFromSamples(sampleRate: Int, samples: JSONArray): ByteArray {
        val rate = if (sampleRate > 0) sampleRate else 24000
        val pcm = ByteArray(samples.length() * 2)
        val buffer = java.nio.ByteBuffer.wrap(pcm).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samples.length()) {
            val sample = samples.optDouble(i, 0.0).coerceIn(-1.0, 1.0)
            buffer.putShort((sample * 32767.0).toInt().toShort())
        }
        val out = java.io.ByteArrayOutputStream(44 + pcm.size)
        fun leInt(v: Int) { out.write(byteArrayOf((v and 255).toByte(), ((v shr 8) and 255).toByte(), ((v shr 16) and 255).toByte(), ((v shr 24) and 255).toByte())) }
        fun leShort(v: Int) { out.write(byteArrayOf((v and 255).toByte(), ((v shr 8) and 255).toByte())) }
        out.write("RIFF".toByteArray()); leInt(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); leInt(16); leShort(1); leShort(1); leInt(rate); leInt(rate * 2); leShort(2); leShort(16)
        out.write("data".toByteArray()); leInt(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    private fun queryName(resolver: android.content.ContentResolver, uri: Uri): String {
        var name = uri.lastPathSegment ?: "selected-file"
        val cursor = try { resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null) } catch (_: Exception) { null }
        cursor?.use { if (it.moveToFirst()) name = it.getString(0) }
        return name.ifBlank { "selected-file" }
    }

    private fun guessMime(name: String): String = when {
        name.lowercase().endsWith(".mp4") -> "video/mp4"
        name.lowercase().endsWith(".mov") -> "video/quicktime"
        name.lowercase().endsWith(".webm") -> "video/webm"
        name.lowercase().endsWith(".png") -> "image/png"
        name.lowercase().endsWith(".jpg") || name.lowercase().endsWith(".jpeg") -> "image/jpeg"
        name.lowercase().endsWith(".flac") -> "audio/flac"
        name.lowercase().endsWith(".mp3") -> "audio/mpeg"
        name.lowercase().endsWith(".m4a") -> "audio/mp4"
        else -> "application/octet-stream"
    }

    private fun escapeName(name: String): String = name.replace("\\\"", "_").replace("\\r", "_").replace("\\n", "_")

'''
        s = s[:start] + decoder + s[end:]

# Make the SSE reader robust: only accept a completed event and surface errors.
old_poll = re.compile(r'    private fun call\(space: String, apiName: String, data: JSONArray, headers: Map<String,String>\): JSONArray \{.*?\n    \}', re.S)
m = old_poll.search(s)
if m:
    # Keep the queue POST but replace the method body with a stable implementation.
    call = '''    private fun call(space: String, apiName: String, data: JSONArray, headers: Map<String,String>): JSONArray {
        val c = URL(space.trimEnd('/') + "/gradio_api/call/" + apiName).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 30000; c.readTimeout = 90000
        c.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
        c.outputStream.use { it.write(JSONObject().put("data", data).toString().toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val body = ((if (code in 200..299) c.inputStream else c.errorStream) ?: error("Empty queue response")).use { it.readBytes() }
        if (code !in 200..299) error("Queue HTTP $code: ${String(body).take(500)}")
        val eventId = JSONObject(String(body, Charsets.UTF_8)).optString("event_id").takeIf { it.isNotBlank() } ?: error("No event id returned")
        return poll(space, apiName, eventId, headers)
    }'''
    s = s[:m.start()] + call + s[m.end():]

p.write_text(s)
print('prepared', p)
