# VideoShare AI Studio server

This service is the remote GPU side of VideoShare Studio. The Android app stays lightweight and sends reference media here.

## Endpoints

- `POST /v1/voice/generate` — multipart `reference` audio + `text`; returns generated WAV.
- `POST /v1/video/animate` — multipart `image` + `motion` video + `mode`; returns generated MP4.
- `GET /health` — service/model status.

The Android client deliberately treats the server as an engine adapter, so the voice system is not hard-coded around one speaker and the animation engine can be replaced without changing the app.

## Recommended engines

Voice: Chatterbox, using the uploaded reference audio as the speaker conditioning input.

Video: a GPU motion-transfer backend such as Motion Mirror/Wan2.1-VACE for full-body + hands, with LivePortrait as a lighter face/head backend.

Only use reference media when you have permission from the person represented or heard. Do not use this system to impersonate people deceptively.

## Deployment

This directory is designed to be copied into a Hugging Face Space or another GPU host. Free GPU availability is variable, so the Android app requires the user to enter the server URL rather than assuming a permanent provider.
