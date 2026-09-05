#!/usr/bin/env bash
set -euo pipefail

# Download the smallest Motion Mirror production backend first.
# Full-body motion uses body + hands + face conditioning.
cd /opt/motion-mirror
motion-mirror download --model dwpose
motion-mirror download --model wan-1.3b-vace

# Chatterbox downloads its voice model on first use.
python3 - <<'PY'
import torch
from chatterbox.tts import ChatterboxTTS
print('CUDA available:', torch.cuda.is_available())
print('Loading Chatterbox model...')
ChatterboxTTS.from_pretrained(device='cuda' if torch.cuda.is_available() else 'cpu')
print('Chatterbox ready')
PY
