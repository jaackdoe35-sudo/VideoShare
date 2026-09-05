from pathlib import Path
p = Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s = p.read_text()
s = s.replace('val text = EditText(this).apply { hint = "Text to speak"; minLines = 4; gravity = Gravity.TOP }', 'val script = EditText(this).apply { hint = "Text to speak"; minLines = 4; gravity = Gravity.TOP }')
s = s.replace('body.addView(text, lp(0,0,0,8))', 'body.addView(script, lp(0,0,0,8))')
s = s.replace('text.text', 'script.text')
s = s.replace('val uploadName = queryName(resolver, uri)', 'val uploadName = uri.lastPathSegment ?: label')
s = s.replace('val uploadMime = resolver.getType(uri) ?: guessMime(uploadName)', 'val uploadMime = resolver.getType(uri) ?: "application/octet-stream"')
s = s.replace('${escapeName(uploadName)}', '$uploadName')

# Replace the existing Gradio result/queue implementation. The old source places upload()
# before downloadResult(), so using upload() as the end marker was unreliable.
start = s.find('    private fun call(')
end = s.find('\n}\n\nprivate object Multipart', start)
if start < 0 or end < 0:
    raise SystemExit('Could not locate GradioSpace implementation')

replacement = r'''    private fun call(space: String, apiName: String, data: JSONArray, headers: Map<String,String>): JSONArray {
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
    }

    private fun poll(space: String, apiName: String, eventId: String, headers: Map<String,String>): JSONArray {
        val c = URL(space.trimEnd('/') + "/gradio_api/call/" + apiName + "/" + eventId).openConnection() as HttpURLConnection
        c.requestMethod = "GET"; c.connectTimeout = 30000; c.readTimeout = 900000
        headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
        var event = ""; var complete: String? = null
        c.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                when {
                    line.startsWith("event:") -> event = line.substringAfter(':').trim()
                    line.startsWith("data:") -> {
                        val dataLine = line.substringAfter(':').trim()
                        if (event == "error") error("AI generation error: ${dataLine.take(700)}")
                        if (event == "complete" && dataLine.startsWith("[")) complete = dataLine
                    }
                }
            }
        }
        return JSONArray(complete ?: error("AI server closed without a completed result"))
    }

    private fun downloadResult(space: String, result: JSONArray, headers: Map<String,String>): ByteArray {
        findFile(result)?.let { return downloadFile(space, it, headers) }
        findAudioTuple(result)?.let { return wavFromSamples(it.first, it.second) }
        error("AI result did not contain a downloadable media result")
    }

    private fun findAudioTuple(value: Any?): Pair<Int, JSONArray>? {
        if (value is JSONArray) {
            if (value.length() >= 2 && value.opt(0) is Number && value.opt(1) is JSONArray) return value.optInt(0) to value.getJSONArray(1)
            for (i in 0 until value.length()) findAudioTuple(value.opt(i))?.let { return it }
        }
        return null
    }

    private fun findFile(value: Any?): JSONObject? {
        if (value is JSONObject) {
            if (value.has("path") || value.has("url")) return value
            val keys = value.keys()
            while (keys.hasNext()) findFile(value.opt(keys.next()))?.let { return it }
        } else if (value is JSONArray) {
            for (i in 0 until value.length()) findFile(value.opt(i))?.let { return it }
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
        c.connectTimeout = 30000; c.readTimeout = 300000
        headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
        if (c.responseCode !in 200..299) error("Result download HTTP ${c.responseCode}")
        return c.inputStream.use { it.readBytes() }
    }

    private fun wavFromSamples(sampleRate: Int, samples: JSONArray): ByteArray {
        val rate = if (sampleRate > 0) sampleRate else 24000
        val pcm = ByteArray(samples.length() * 2)
        val buffer = java.nio.ByteBuffer.wrap(pcm).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samples.length()) buffer.putShort((samples.optDouble(i, 0.0).coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort())
        val out = java.io.ByteArrayOutputStream(44 + pcm.size)
        fun leInt(v: Int) { out.write(byteArrayOf((v and 255).toByte(), ((v shr 8) and 255).toByte(), ((v shr 16) and 255).toByte(), ((v shr 24) and 255).toByte())) }
        fun leShort(v: Int) { out.write(byteArrayOf((v and 255).toByte(), ((v shr 8) and 255).toByte())) }
        out.write("RIFF".toByteArray()); leInt(36 + pcm.size); out.write("WAVE".toByteArray()); out.write("fmt ".toByteArray()); leInt(16); leShort(1); leShort(1); leInt(rate); leInt(rate * 2); leShort(2); leShort(16); out.write("data".toByteArray()); leInt(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    private fun upload(space: String, resolver: android.content.ContentResolver, uri: Uri, label: String, headers: Map<String,String>): UploadResult {
        val boundary = "----VideoShareUpload${UUID.randomUUID()}"
        val name = uri.lastPathSegment ?: label
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val c = URL(space.trimEnd('/') + "/gradio_api/upload").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 30000; c.readTimeout = 180000
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
        c.outputStream.use { out ->
            fun line(x:String){out.write((x+"\r\n").toByteArray())}
            line("--$boundary"); line("Content-Disposition: form-data; name=\"files\"; filename=\"$name\""); line("Content-Type: $mime"); line("")
            resolver.openInputStream(uri)?.use { it.copyTo(out) } ?: error("Cannot read selected file")
            line(""); line("--$boundary--")
        }
        val code=c.responseCode
        val body=(if(code in 200..299)c.inputStream else c.errorStream).use{it.readBytes()}
        if(code !in 200..299)error("Upload HTTP $code: ${String(body).take(500)}")
        val first=JSONArray(String(body)).opt(0)
        return if(first is JSONObject) UploadResult(first.optString("path"),first.optString("url").ifEmpty{null},first.optString("orig_name",name)) else UploadResult(first.toString(),null,name)
    }

    private fun fileData(upload: UploadResult): JSONObject = JSONObject().apply {
        put("path", upload.path); if(upload.url!=null) put("url", upload.url); put("orig_name", upload.origName); put("meta", JSONObject().put("_type","gradio.FileData"))
    }
'''
s = s[:start] + replacement + s[end:]
p.write_text(s)
print('prepared', p)
