from pathlib import Path
p = Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s = p.read_text()
s = s.replace('https://resembleai-chatterbox-flash-demo.hf.space', 'https://evalstate-chatterbox.hf.space')
s = s.replace('https://resembleai-chatterbox-multilingual-tts.hf.space', 'https://evalstate-chatterbox.hf.space')
s = s.replace('https://resembleai-chatterbox.hf.space', 'https://evalstate-chatterbox.hf.space')
s = s.replace('generate_tts_audio', 'generate_tts_audio_mcpui')
p.write_text(s)
print('voice engine patched to verified Evalstate Chatterbox API')
