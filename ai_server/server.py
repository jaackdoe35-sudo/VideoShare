from __future__ import annotations

import os
import shutil
import subprocess
import uuid
from pathlib import Path

from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.responses import FileResponse

APP = FastAPI(title="VideoShare AI Server", version="1.0")
ROOT = Path(os.getenv("VIDEOSHARE_WORKDIR", "/tmp/videoshare"))
ROOT.mkdir(parents=True, exist_ok=True)
MOTION_MIRROR_DIR = Path(os.getenv("MOTION_MIRROR_DIR", "/opt/motion-mirror"))


def _save_upload(upload: UploadFile, directory: Path, fallback_suffix: str) -> Path:
    directory.mkdir(parents=True, exist_ok=True)
    suffix = Path(upload.filename or "").suffix or fallback_suffix
    path = directory / f"{uuid.uuid4().hex}{suffix}"
    with path.open("wb") as dst:
        shutil.copyfileobj(upload.file, dst)
    return path


@APP.get("/health")
def health():
    return {
        "ok": True,
        "voice": "chatterbox",
        "video": "motion-mirror/wan-vace",
        "gpu": _gpu_available(),
    }


def _gpu_available() -> bool:
    try:
        import torch
        return bool(torch.cuda.is_available())
    except Exception:
        return False


@APP.post("/v1/voice/generate")
def generate_voice(reference: UploadFile = File(...), text: str = Form(...)):
    if not text.strip():
        raise HTTPException(400, "text is required")
    job = ROOT / uuid.uuid4().hex
    job.mkdir()
    ref = _save_upload(reference, job, ".wav")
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
    image_path = _save_upload(image, job, ".png")
    motion_path = _save_upload(motion, job, ".mp4")
    backend = os.getenv("MOTION_BACKEND", "wan-1.3b-vace")
    if mode.lower().startswith("full") or mode.lower().startswith("upper"):
        backend = os.getenv("MOTION_BODY_BACKEND", backend)
    elif mode.lower().startswith("automatic"):
        backend = os.getenv("MOTION_AUTO_BACKEND", backend)
    elif mode.lower().startswith("face"):
        raise HTTPException(501, "Face/head mode is reserved for the LivePortrait adapter; use Automatic or Full body for Motion Mirror")
    if not MOTION_MIRROR_DIR.exists():
        raise HTTPException(503, "Motion Mirror is not installed on this server")
    output_dir = job / "outputs"
    output_dir.mkdir()
    try:
        cmd = [
            "motion-mirror", "run", str(image_path), str(motion_path),
            "--backend", backend,
            "--frames", os.getenv("MOTION_FRAMES", "81"),
            "--resolution", os.getenv("MOTION_RESOLUTION", "480x832"),
            "--output-dir", str(output_dir),
            "--offload-model", "--t5-cpu",
        ]
        if os.getenv("MOTION_FAST", "0") == "1":
            cmd.append("--fast")
        subprocess.run(cmd, cwd=MOTION_MIRROR_DIR, check=True, timeout=int(os.getenv("MOTION_TIMEOUT", "3600")))
        produced = output_dir / "result.mp4"
        if not produced.exists():
            candidates = list(output_dir.glob("*.mp4"))
            if not candidates:
                raise RuntimeError("Motion Mirror completed without an MP4 result")
            produced = candidates[0]
        shutil.copy2(produced, job / "result.mp4")
    except subprocess.TimeoutExpired as exc:
        raise HTTPException(504, "animation timed out") from exc
    except subprocess.CalledProcessError as exc:
        raise HTTPException(500, f"animation engine exited with code {exc.returncode}") from exc
    except Exception as exc:
        raise HTTPException(500, f"animation failed: {exc}") from exc
    return FileResponse(job / "result.mp4", media_type="video/mp4", filename="videoshare-animation.mp4")
