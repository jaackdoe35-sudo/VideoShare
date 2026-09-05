from pathlib import Path
p = Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s = p.read_text()
s = s.replace('https://resembleai-chatterbox-flash-demo.hf.space', 'https://resembleai-chatterbox-multilingual-tts.hf.space')
s = s.replace('return downloadResult(space, call(space, "generate", data, headers), headers)', 'return downloadResult(space, call(space, "generate_tts_audio", JSONArray().put(text).put("en").put(fileData(ref)), headers), headers)')
s = s.replace('val data = JSONArray().put(text).put(fileData(ref)).put(12).put(0.6).put(1.0).put(0.2).put(0.5).put(0)\n        return downloadResult(space, call(space, "generate", data, headers), headers)', 'return downloadResult(space, call(space, "generate_tts_audio", JSONArray().put(text).put("en").put(fileData(ref)), headers), headers)')
p.write_text(s)
print('voice engine patched')
