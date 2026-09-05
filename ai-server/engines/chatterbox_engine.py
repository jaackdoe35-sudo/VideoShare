"""Chatterbox adapter.

The model is loaded lazily so /health can start without loading a multi-GB model.
"""

import os

_model = None


def _get_model():
    global _model
    if _model is None:
        from chatterbox.tts import ChatterboxTTS
        import torch
        device = os.getenv("CHATTERBOX_DEVICE", "cuda" if torch.cuda.is_available() else "cpu")
        _model = ChatterboxTTS.from_pretrained(device=device)
    return _model


def generate_voice(reference_audio: str, text: str, output_wav: str):
    import torchaudio
    model = _get_model()
    wav = model.generate(text, audio_prompt_path=reference_audio)
    torchaudio.save(output_wav, wav.cpu(), model.sr)
