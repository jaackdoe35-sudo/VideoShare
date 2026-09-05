from pathlib import Path
p = Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s = p.read_text()
s = s.replace('https://resembleai-chatterbox-flash-demo.hf.space', 'https://resembleai-chatterbox.hf.space')
s = s.replace('https://resembleai-chatterbox-multilingual-tts.hf.space', 'https://resembleai-chatterbox.hf.space')
old='val data = JSONArray().put(text).put(fileData(ref)).put(12).put(0.6).put(1.0).put(0.2).put(0.5).put(0)\n        return downloadResult(space, call(space, "generate", data, headers), headers)'
new='val data = JSONArray().put(text).put(fileData(ref)).put(0.5).put(0.8).put(0).put(0.5)\n        return downloadResult(space, call(space, "generate_tts_audio", data, headers), headers)'
s=s.replace(old,new)
p.write_text(s)
print('voice engine patched to current official Chatterbox endpoint')
