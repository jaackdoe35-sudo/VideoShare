import os
import tempfile
from pathlib import Path
from fastapi import FastAPI, File, Form, UploadFile, HTTPException
from fastapi.responses import Response

app = FastAPI(title="VideoShare AI Studio", version="0.1.0")

VOICE_ENGINE = os.getenv("VOICE_ENGINE", "chatterbox")
VIDEO_ENGINE = os.getenv("VIDEO_ENGINE", "motion-mirror")

@app.get("/health")
def health():
    return {"ok": True, "voice_engine": VOICE_ENGINE, "video_engine": VIDEO_ENGINE}

@app.post("/v1/voice/generate")
async def voice_generate(reference: UploadFile = File(...), text: str = Form(...)):
    if not text.strip():
        raise HTTPException(400, "text is required")
    with tempfile.TemporaryDirectory() as td:
        ref = Path(td) / (reference.filename or "reference.wav")
        out = Path(td) / "voice.wav"
        ref.write_bytes(await reference.read())
        try:
            from engines.chatterbox_engine import generate_voice
            generate_voice(str(ref), text.strip(), str(out))
        except ImportError as e:
            raise HTTPException(503, f"voice engine is not installed: {e}")
        except Exception as e:
            raise HTTPException(500, f"voice generation failed: {e}")
        return Response(content=out.read_bytes(), media_type="audio/wav", headers={"Content-Disposition": "attachment; filename=videoshare-voice.wav"})

@app.post("/v1/video/animate")
async def video_animate(image: UploadFile = File(...), motion: UploadFile = File(...), mode: str = Form("Automatic")):
    with tempfile.TemporaryDirectory() as td:
        image_path = Path(td) / (image.filename or "character.jpg")
        motion_path = Path(td) / (motion.filename or "motion.mp4")
        out = Path(td) / "animation.mp4"
        image_path.write_bytes(await image.read())
        motion_path.write_bytes(await motion.read())
        try:
            from engines.motion_engine import generate_animation
            generate_animation(str(image_path), str(motion_path), mode, str(out))
        except ImportError as e:
            raise HTTPException(503, f"video engine is not installed: {e}")
        except Exception as e:
            raise HTTPException(500, f"animation failed: {e}")
        return Response(content=out.read_bytes(), media_type="video/mp4", headers={"Content-Disposition": "attachment; filename=videoshare-animation.mp4"})
