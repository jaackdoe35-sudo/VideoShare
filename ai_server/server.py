from __future__ import annotations

import os
import shutil
import subprocess
import tempfile
import uuid
from pathlib import Path

from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.responses import FileResponse

APP = FastAPI(title="VideoShare AI Server", version="1.0")
ROOT = Path(os.getenv("VIDEOSHARE_WORKDIR", "/tmp/videoshare"))
ROOT.mkdir(parents=True, exist_ok=True)
MOTION_MIRROR_DIR = Path(os.getenv("MOTION_MIRROR_DIR", "/opt/motion-mirror"))


def _save_upload(upload: UploadFile, directory: Path, suffix: str = "") -> Path:
    directory.mkdir(parents=True, exist_ok=True)
    path = directory / f"{uuid.uuid4().hex}{suffix}"
    with path.open("wb") as dst:
        shutil.copyfileobj(upload.file, dst)
    return path


@APP.get("/health")
def health():
    return {"ok": True, "voice": "chatterbox", "video": "motion-mirror/wan-vace"}


@APP.post("/v1/voice/generate")
def generate_voice(
    reference: UploadFile = File(...),
    text: str = Form(...),
):
    if not text.strip():
        raise HTTPException(400, "text is required")
    job = ROOT / uuid.uuid4().hex
    job.mkdir()
    ref = _save_upload(reference, job, Path(reference.filename or "ref.wav").suffix or ".wav")
    out = job / "voice.wav"
    try:
        import torch
        import torchaudio as ta
        from chatterbox.tts import ChatterboxTTS
        device = "cuda" if torch.cuda.is_available() else "cpu"
        model = ChatterboxTTS.from_pretrained(device=device)
        wav = model.generate(text.strip(), audio_prompt_path=str(ref))
        ta.save(str(out), wav, model.sr)
    except Exception as exc:
        shutil.rmtree(job, ignore_errors=True)
        raise HTTPException(500, f"voice generation failed: {exc}") from exc
    return FileResponse(out, media_type="audio/wav", filename="videoshare-voice.wav")


@APP.post("/v1/video/animate")
def animate_video(
    image: UploadFile = File(...),
    motion: UploadFile = File(...),
    mode: str = Form("Automatic"),
):
    job = ROOT / uuid.uuid4().hex
    job.mkdir()
    image_path = _save_upload(image, job, Path(image.filename or "character.png").suffix or ".png")
    motion_path = _save_upload(motion, job, Path(motion.filename or "motion.mp4").suffix or ".mp4")
    output = job / "result.mp4"
    backend = os.getenv("MOTION_BACKEND", "wan-1.3b-vace")
    if mode.lower().startswith("face"):
        backend = "liveportrait"
    if not MOTION_MIRROR_DIR.exists():
        raise HTTPException(503, "Motion Mirror is not installed on this server")
    try:
        cmd = [
            "motion-mirror", "run", str(image_path), str(motion_path),
            "--backend", backend, "--frames", os.getenv("MOTION_FRAMES", "81"),
            "--resolution", os.getenv("MOTION_RESOLUTION", "480x832"),
            "--offload-model", "--t5-cpu",
        ]
        subprocess.run(cmd, cwd=MOTION_MIRROR_DIR, check=True, timeout=int(os.getenv("MOTION_TIMEOUT", "3600")))
        produced = MOTION_MIRROR_DIR / "outputs" / "result.mp4"
        if not produced.exists():
            raise RuntimeError("Motion Mirror completed without result.mp4")
        shutil.copy2(produced, output)
    except subprocess.TimeoutExpired as exc:
        raise HTTPException(504, "animation timed out") from exc
    except Exception as exc:
        raise HTTPException(500, f"animation failed: {exc}") from exc
    return FileResponse(output, media_type="video/mp4", filename="videoshare-animation.mp4")
