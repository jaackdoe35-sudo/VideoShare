from pathlib import Path
p=Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s=p.read_text()
checks=['queryName(', 'guessMime(', 'escapeName(', 'uploadMime', 'private fun poll(']
for x in checks:
    if x in s and x in ('queryName(', 'guessMime(', 'escapeName('):
        raise SystemExit(f'unresolved helper remains: {x}')
for required in ['private fun poll(', 'private fun downloadResult(', 'private fun findAudioTuple(', 'private fun wavFromSamples(']:
    if required not in s: raise SystemExit(f'missing required method: {required}')
print('Studio source checks passed')
