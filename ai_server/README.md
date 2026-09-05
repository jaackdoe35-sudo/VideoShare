# VideoShare AI Studio backend

The Android app remains model-agnostic. It uploads reference media to this server and receives generated WAV/MP4 files.

## Voice

`POST /v1/voice/generate` accepts `reference` audio and `text`. The reference is passed to Chatterbox as the speaker prompt, so the implementation is not tied to a particular voice.

## Video

`POST /v1/video/animate` accepts `image`, `motion`, and `mode`. Full-body modes target Motion Mirror/Wan-VACE; face/head mode can target LivePortrait.

The heavy models are intentionally server-side because they are not practical to bundle into a Redmi Note 14 APK.

## Safety

Only use reference voices and source media with permission. The Android UI requires an explicit permission confirmation before generation.
