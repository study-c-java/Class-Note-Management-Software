@echo off
setlocal
title Qwen3-ASR 0.6B
echo Starting Qwen3-ASR in Ubuntu-24.04...
echo Computer URL: http://127.0.0.1:8000/v1
powershell.exe -NoProfile -Command "$networks = @(Get-NetIPConfiguration -ErrorAction SilentlyContinue | Where-Object { $_.IPv4DefaultGateway -and $_.IPv4Address }); if ($networks.Count -eq 0) { Write-Output 'Phone URL unavailable: connect Windows to Wi-Fi or Ethernet.' }; foreach ($network in $networks) { foreach ($address in $network.IPv4Address) { Write-Output ('Phone URL ({0}): http://{1}:8000/v1' -f $network.InterfaceAlias, $address.IPAddress) } }"
set "CHECK_ARG="
if /I "%~1"=="--check" set "CHECK_ARG=--check"
type "%~f0" | wsl.exe -d Ubuntu-24.04 -- bash -lc "set -o pipefail; if ! test -x ~/.qwen3-asr/bin/python; then echo Qwen3-ASR Python environment is missing.; exit 1; fi; sed '1,/^# BEGIN PYTHON/d' | ~/.qwen3-asr/bin/python -u - %CHECK_ARG%"
set "RESULT=%ERRORLEVEL%"
if /I "%~1"=="--check" exit /b %RESULT%
echo.
echo Qwen3-ASR exited with code %RESULT%.
pause
exit /b %RESULT%

# BEGIN PYTHON
import io
import hashlib
import json
import os
import secrets
import subprocess
import sys
import threading
import traceback
from pathlib import Path
from urllib.error import URLError
from urllib.request import Request, urlopen

import soundfile
import torch
import uvicorn
from fastapi import Depends, FastAPI, File, Form, Header, HTTPException, UploadFile
from fastapi.responses import JSONResponse
from qwen_asr import Qwen3ASRModel

MODEL_ID = "Qwen/Qwen3-ASR-0.6B"
MODEL_MIRROR = "https://modelscope.cn/models/Qwen/Qwen3-ASR-0.6B/resolve/master/"
MODEL_FILES = {
    "config.json": "76d3ae4601ce939830b2517f4a6cadb86cc51316c3900af6b020b051c21a478c",
    "generation_config.json": "1da527824d81e07118facff437e03f2e24a23311e3bdeb2368973fe77e5f275c",
    "chat_template.json": "75a8cfca24f00de72d796fbfed6858fc9614ef3dabd8696684cc3bc03a9c58ff",
    "merges.txt": "8831e4f1a044471340f7c0a83d7bd71306a5b867e95fd870f74d0c5308a904d5",
    "preprocessor_config.json": "45e120a4eda2c20c5d7f2ea9354e63536bf35e27aa573fb7cdf78017b378770d",
    "tokenizer_config.json": "4942d005604266809309cabc9f4e9cb89ce855d59b14681fdc0e1cc62ea26c4c",
    "vocab.json": "ca10d7e9fb3ed18575dd1e277a2579c16d108e32f27439684afa0e10b1440910",
    "model.safetensors": "79d6cbd4c98c7bbffe9db2edac07f56cd6637d0d5944b27f6c2b8353840323ea",
}
MAX_AUDIO_BYTES = 25 * 1024 * 1024

if "--check" in sys.argv:
    print("Qwen3-ASR, PyTorch and the HTTP server dependencies imported successfully.")
    sys.exit(0)

key_path = Path.home() / ".qwen3-asr" / "keshiasr-api-key"
try:
    with key_path.open(encoding="ascii") as handle:
        api_key = handle.read().strip()
except FileNotFoundError:
    api_key = secrets.token_hex(24)
    descriptor = os.open(key_path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="ascii") as handle:
        handle.write(api_key + "\n")
if not api_key:
    raise RuntimeError("The saved API key is empty.")


def print_connection():
    print("API Key: " + api_key)


try:
    check = Request("http://127.0.0.1:8000/v1/models", headers={"Authorization": "Bearer " + api_key})
    with urlopen(check, timeout=2) as response:
        existing_models = json.load(response).get("data", [])
    if any(item.get("id") == MODEL_ID for item in existing_models):
        print("Qwen3-ASR is already running.")
        print_connection()
        sys.exit(0)
except URLError as error:
    if getattr(error, "code", None) == 503:
        body = json.load(error)
        if body.get("model") == MODEL_ID:
            print_connection()
            print("The existing service reports: " + body.get("detail", "preparing model"))
            sys.exit(0)
except (TimeoutError, ValueError):
    pass

recognizer = None
model_status = "model_loading"


def prepare_model():
    global recognizer, model_status
    target = key_path.parent / "model-0.6b"
    target.mkdir(exist_ok=True)
    try:
        for name, digest in MODEL_FILES.items():
            destination = target / name
            if destination.is_file():
                continue
            partial = target / (name + ".part")
            print("Downloading from ModelScope: " + name)
            download = subprocess.run(
                ["curl", "--fail", "--location", "--continue-at", "-", "--connect-timeout", "15",
                 "--retry", "4", "--speed-time", "60", "--speed-limit", "1024",
                 "--output", str(partial), MODEL_MIRROR + name],
            )
            if not partial.is_file():
                download.check_returncode()
                raise FileNotFoundError(name)
            with partial.open("rb") as handle:
                verified = hashlib.file_digest(handle, "sha256").hexdigest() == digest
            if not verified:
                download.check_returncode()
                partial.unlink()
                raise ValueError("Model file checksum mismatch: " + name)
            partial.replace(destination)
        print("Loading verified Qwen3-ASR weights on CPU.")
        torch.set_num_threads(min(8, torch.get_num_threads()))
        recognizer = Qwen3ASRModel.from_pretrained(
            str(target), dtype=torch.float32, device_map="cpu", local_files_only=True,
            max_inference_batch_size=1, max_new_tokens=512,
        )
        print("Qwen3-ASR is ready for transcription.")
    except Exception:
        model_status = "model_preparation_failed"
        traceback.print_exc()
        print("Close this window and start again to resume an incomplete model download.")


def authorize(authorization: str = Header(default="")):
    expected = ("Bearer " + api_key).encode("ascii")
    if not secrets.compare_digest(authorization.encode("utf-8"), expected):
        raise HTTPException(status_code=401, detail="Invalid API key")


app = FastAPI(dependencies=[Depends(authorize)])


@app.get("/v1/models")
def models():
    if recognizer is None:
        return JSONResponse({"detail": model_status, "model": MODEL_ID}, status_code=503)
    return {"object": "list", "data": [{"id": MODEL_ID, "object": "model"}]}


@app.post("/v1/audio/transcriptions")
async def transcribe(
    file: UploadFile = File(...),
    model: str = Form(...),
    response_format: str = Form("json"),
):
    if model != MODEL_ID or response_format != "json":
        raise HTTPException(status_code=400, detail="Use Qwen/Qwen3-ASR-0.6B and json")
    if recognizer is None:
        return JSONResponse({"detail": model_status, "model": MODEL_ID}, status_code=503)
    contents = await file.read(MAX_AUDIO_BYTES + 1)
    if len(contents) > MAX_AUDIO_BYTES:
        raise HTTPException(status_code=413, detail="Audio file is too large")
    try:
        samples, sample_rate = soundfile.read(io.BytesIO(contents), dtype="float32")
    except (ValueError, soundfile.LibsndfileError) as error:
        raise HTTPException(status_code=400, detail="Invalid audio file") from error
    if not len(samples):
        raise HTTPException(status_code=400, detail="Empty audio file")
    result = recognizer.transcribe(audio=(samples, sample_rate), language=None)
    return {"text": result[0].text}


print_connection()
threading.Thread(target=prepare_model, daemon=True).start()
uvicorn.run(app, host="0.0.0.0", port=8000)
