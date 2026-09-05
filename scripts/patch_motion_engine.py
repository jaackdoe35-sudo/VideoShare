from pathlib import Path
p=Path('app/src/main/java/com/videoshare/app/StudioActivity.kt')
s=p.read_text()
s=s.replace('https://klingteam-liveportrait.hf.space','https://hugging-apps-wan2-2-animate-2-14b.hf.space')
s=s.replace('GradioSpace.generateLivePortrait(MOTION_SPACE, contentResolver, image, motion, authHeaders())','GradioSpace.generateWanAnimate(MOTION_SPACE, contentResolver, image, motion, authHeaders())')
s=s.replace('Animate a portrait image from a reference/driving video using LivePortrait on free ZeroGPU.','Animate a character image from a reference/driving video using Wan-Animate-2 on free ZeroGPU.')
s=s.replace('Best results: a clear portrait and a square head-focused driving video with a neutral first frame.','Best results: a clear character image and a short 1–2 second driving video with visible face and body motion.')
old='''    fun generateLivePortrait(space: String, resolver: android.content.ContentResolver, image: Uri, motion: Uri, headers: Map<String,String>): ByteArray {
        val img = upload(space, resolver, image, "character", headers)
        val vid = upload(space, resolver, motion, "driving-video", headers)
        val data = JSONArray().put(fileData(img)).put(fileData(vid)).put(true).put(true).put(true)
        return downloadResult(space, call(space, "gpu_wrapped_execute_video", data, headers), headers)
    }'''
new='''    fun generateWanAnimate(space: String, resolver: android.content.ContentResolver, image: Uri, motion: Uri, headers: Map<String,String>): ByteArray {
        val img = upload(space, resolver, image, "character.jpg", headers)
        val vid = upload(space, resolver, motion, "driving.mp4", headers)
        val data = JSONArray().put(fileData(img)).put(fileData(vid)).put("a person").put(2.0).put(480).put(384).put(4).put(1.0).put(5.0).put("").put(0)
        return downloadResult(space, call(space, "animate", data, headers), headers)
    }'''
if old not in s: raise SystemExit('LivePortrait function block not found')
s=s.replace(old,new)
p.write_text(s)
print('patched Wan-Animate-2 motion engine')
