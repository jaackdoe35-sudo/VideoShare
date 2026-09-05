from pathlib import Path

p = Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s = p.read_text(encoding='utf-8')

for x in ('queryName(', 'guessMime(', 'escapeName('):
    if x in s:
        raise SystemExit(f'unresolved helper remains: {x}')

required = (
    'private fun poll(',
    'private fun downloadResult(',
    'private fun findAudioTuple(',
    'private fun wavFromSamples(',
    'resembleai-chatterbox-turbo-demo.hf.space',
    'call(space, "generate"',
    'generateWanAnimate2(',
    'hugging-apps-wan2-2-animate-2-14b.hf.space',
    'call(space, "animate"',
)
for x in required:
    if x not in s:
        raise SystemExit(f'missing required Studio runtime element: {x}')

if 'generateLivePortrait(' in s or 'liveportrait' in s.lower():
    raise SystemExit('old LivePortrait engine reference remains in StudioActivity.kt')

print('Studio source checks passed')
