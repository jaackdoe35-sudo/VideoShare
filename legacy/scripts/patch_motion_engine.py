from pathlib import Path
import re

p = Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s = p.read_text()
s = s.replace('https://klingteam-liveportrait.hf.space', 'https://hugging-apps-wan2-2-animate-2-14b.hf.space')
s = s.replace('GradioSpace.generateLivePortrait(MOTION_SPACE, contentResolver, image, motion, authHeaders())', 'GradioSpace.generateWanAnimate(MOTION_SPACE, contentResolver, image, motion, authHeaders())')
s = s.replace('LivePortrait works best with a clear portrait and a square driving video focused on the head.', 'Wan-Animate-2 works best with a clear character image and a short driving video with visible face/body motion.')
s = s.replace('The free LivePortrait ZeroGPU engine is for portrait/head motion. Full-body Motion Mirror can be added later through a dedicated free Space.', 'Wan-Animate-2 runs on a public ZeroGPU Space with low-cost settings.')

# The current StudioActivity already contains the final Wan-Animate-2 method.
# Make this patch safe to rerun so the build cannot fail merely because the
# older generateLivePortrait block is no longer present.
if 'fun generateWanAnimate2(' in s:
    p.write_text(s)
    print('motion engine already uses Wan-Animate-2; no patch needed')
    raise SystemExit(0)

if 'fun generateWanAnimate(' not in s:
    pattern = r'(?s)    fun generateLivePortrait\s*\([^)]*\)\s*:\s*ByteArray\s*\{.*?\n    \}\s*\n\s*private fun upload'
    replacement = '''    fun generateWanAnimate(space: String, resolver: android.content.ContentResolver, image: Uri, motion: Uri, headers: Map<String,String>): ByteArray {
        val img = upload(space, resolver, image, "character.jpg", headers)
        val vid = upload(space, resolver, motion, "driving.mp4", headers)
        val data = JSONArray().put(fileData(img)).put(fileData(vid)).put("a person").put(2.0).put(480).put(384).put(4).put(1.0).put(5.0).put("").put(0)
        return downloadResult(space, call(space, "animate", data, headers), headers)
    }

    private fun upload'''
    ns, n = re.subn(pattern, replacement, s, count=1)
    if n != 1:
        raise SystemExit('Could not locate any generateLivePortrait function block')
    s = ns

p.write_text(s)
print('motion engine patched/idempotent for Wan-Animate-2')
