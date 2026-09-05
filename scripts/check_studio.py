from pathlib import Path
p=Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s=p.read_text()
for x in ('queryName(', 'guessMime(', 'escapeName('):
    if x in s: raise SystemExit(f'unresolved helper remains: {x}')
required=(
    'private fun poll(',
    'private fun downloadResult(',
    'private fun findAudioTuple(',
    'private fun wavFromSamples(',
    'resembleai-chatterbox.hf.space',
    'generateWanAnimate(',
    'hugging-apps-wan2-2-animate-2-14b.hf.space',
    'call(space, "generate"',
    'call(space, "animate"',
)
for x in required:
    if x not in s: raise SystemExit(f'missing required Studio runtime element: {x}')
print('Studio source checks passed')
