from __future__ import annotations

import os
import shutil
import uuid
from pathlib import Path

from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.responses import FileResponse

APP = FastAPI(title="VideoShare AI Server", version="1.1")
ROOT = Path(os.getenv("VIDEOSHARE_WORKDIR", "/tmp/videoshare"))
ROOT.mkdir(parents=True, exist_ok=True)

CHATTERBOX_SPACE = os.getenv("CHATTERBOX_SPACE", "ResembleAI/chatterbox-turbo-demo")
WAN_ANIMATE_SPACE = os.getenv("WAN_ANIMATE_SPACE", "hugging-apps/wan2-2-animate-2-14b")
HF_TOKEN = os.getenv("HF_TOKEN", "").strip()


def _save_upload(upload: UploadFile, directory: Path, fallback_suffix: str) -> Path:
    directory.mkdir(parents=True, exist_ok=True)
    suffix = Path(upload.filename or "").suffix or fallback_suffix
    path = directory / f"{uuid.uuid4().hex}{suffix}"
    with path.open("wb") as dst:
        shutil.copyfileobj(upload.file, dst)
    return path


def _headers() -> dict[str, str]:
    return {"Authorization": f"Bearer {HF_TOKEN}"} if HF_TOKEN else {}


def _gpu_available() -> bool:
    try:
        import torch
        return bool(torch.cuda.is_available())
    except Exception:
        return False


@APP.get("/health")
def health():
    return {
        "ok": True,
        "voice": f"chatterbox-turbo/{CHATTERBOX_SPACE}",
        "video": f"wan-animate-2/{WAN_ANIMATE_SPACE}",
        "gpu": _gpu_available(),
    }


@APP.post("/v1/voice/generate")
def generate_voice(reference: UploadFile = File(...), text: str = Form(...)):
    if not text.strip():
        raise HTTPException(400, "text is required")
    job = ROOT / uuid.uuid4().hex
    job.mkdir()
    ref = _save_upload(reference, job, ".wav")
    out = job / "voice.wav"
    try:
        from gradio_client import Client, handle_file

        client = Client(CHATTERBOX_SPACE, token=HF_TOKEN or None)
        result = client.predict(
            text.strip(),
            handle_file(str(ref)),
            0.8,
            0,
            0.0,
            0.95,
            1000,
            1.2,
            True,
            api_name="/generate",
        )
        output = result[0] if isinstance(result, tuple) else result
        if isinstance(output, dict):
            output = output.get("path") or output.get("url")
        if not output:
            raise RuntimeError("Chatterbox returned no audio output")
        output_path = Path(str(output))
        if output_path.exists():
            shutil.copy2(output_path, out)
        else:
            raise RuntimeError(f"Chatterbox returned an inaccessible output: {output}")
    except Exception as exc:
        shutil.rmtree(job, ignore_errors=True)
        raise HTTPException(502, f"Chatterbox Turbo generation failed: {exc}") from exc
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
    output = job / "animation.mp4"
    try:
        from gradio_client import Client, handle_file

        client = Client(WAN_ANIMATE_SPACE, token=HF_TOKEN or None)
        prompt = "a person"
        result = client.predict(
            handle_file(str(image_path)),
            handle_file(str(motion_path)),
            prompt,
            2.0,
            480,
            384,
            6,
            1.0,
            5.0,
            "",
            0,
            api_name="/animate",
        )
        output_value = result[0] if isinstance(result, tuple) else result
        if isinstance(output_value, dict):
            output_value = output_value.get("path") or output_value.get("url")
        if not output_value:
            raise RuntimeError("Wan-Animate-2 returned no video output")
        output_path = Path(str(output_value))
        if not output_path.exists():
            raise RuntimeError(f"Wan-Animate-2 returned an inaccessible output: {output_value}")
        shutil.copy2(output_path, output)
    except Exception as exc:
        shutil.rmtree(job, ignore_errors=True)
        raise HTTPException(502, f"Wan-Animate-2 generation failed: {exc}") from exc
    return FileResponse(output, media_type="video/mp4", filename="videoshare-animation.mp4")
