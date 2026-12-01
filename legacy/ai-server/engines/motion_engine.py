"""Motion-transfer adapter.

The Android contract stays stable while the GPU backend can be Motion Mirror,
LivePortrait, or another compatible implementation. Configure the executable
with MOTION_COMMAND. The command receives image, motion video, mode and output
paths through environment variables.
"""

import os
import shlex
import subprocess


def generate_animation(image: str, motion: str, mode: str, output_mp4: str):
    command = os.getenv("MOTION_COMMAND", "")
    if not command:
        raise RuntimeError("MOTION_COMMAND is not configured")
    env = os.environ.copy()
    env.update({
        "VIDEOSHARE_IMAGE": image,
        "VIDEOSHARE_MOTION": motion,
        "VIDEOSHARE_MODE": mode,
        "VIDEOSHARE_OUTPUT": output_mp4,
    })
    completed = subprocess.run(shlex.split(command), env=env, capture_output=True, text=True, timeout=1800)
    if completed.returncode != 0:
        raise RuntimeError(completed.stderr[-2000:] or "motion engine exited with an error")
    if not os.path.exists(output_mp4):
        raise RuntimeError("motion engine finished without creating the MP4")
