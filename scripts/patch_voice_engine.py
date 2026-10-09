from pathlib import Path
import re
p=Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s=p.read_text()
s=re.sub(r'https://[^" ]*chatterbox[^" ]*\.hf\.space','https://resembleai-chatterbox-turbo-demo.hf.space',s)
# Only patch the first matching call (the voice engine). Do not rewrite
# the later Wan-Animate-2 call from "animate" to "generate".
s, replacements = re.subn(
    r'call\(space,\s*"[^"]+"\s*,\s*data\s*,\s*headers\)',
    'call(space, "generate", data, headers)',
    s,
    count=1,
)
if replacements != 1:
    raise SystemExit('Could not locate the voice-engine Gradio call to patch')
p.write_text(s)
print('voice engine patched to Chatterbox Turbo ZeroGPU API')
