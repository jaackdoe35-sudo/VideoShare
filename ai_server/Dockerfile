FROM nvidia/cuda:12.4.1-cudnn-runtime-ubuntu22.04

ENV DEBIAN_FRONTEND=noninteractive PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1
RUN apt-get update && apt-get install -y python3 python3-pip ffmpeg git && rm -rf /var/lib/apt/lists/*
WORKDIR /opt/videoshare
COPY requirements.txt .
RUN python3 -m pip install --upgrade pip \
    && python3 -m pip install -r requirements.txt \
    && python3 -m pip install torch torchvision --index-url https://download.pytorch.org/whl/cu124 \
    && git clone --depth 1 https://github.com/halli75/motion-mirror.git /opt/motion-mirror \
    && python3 -m pip install -e "/opt/motion-mirror[cuda,gpu-inference]"
COPY server.py .
EXPOSE 8000
CMD ["python3", "-m", "uvicorn", "server:APP", "--host", "0.0.0.0", "--port", "8000"]
