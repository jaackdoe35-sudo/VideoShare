from pathlib import Path
import re
p=Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s=p.read_text()
s=re.sub(r'https://[^" ]*chatterbox[^" ]*\.hf\.space','https://evalstate-chatterbox.hf.space',s)
s=re.sub(r'call\(space,\s*"[^"]+"\s*,\s*data\s*,\s*headers\)', 'call(space, "generate_tts_audio_mcpui", data, headers)', s)
p.write_text(s)
print('voice engine patched to verified Evalstate Chatterbox API')
