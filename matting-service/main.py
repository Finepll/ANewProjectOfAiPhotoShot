import logging
import os
import threading
from io import BytesIO
from pathlib import Path

from fastapi import FastAPI, File, HTTPException, UploadFile
from fastapi.responses import Response
from PIL import Image, ImageOps, UnidentifiedImageError
from rembg import new_session, remove

ENGINE = "u2net_human_seg"
MAX_UPLOAD_BYTES = 10 * 1024 * 1024
MAX_SIDE = 1600

os.environ["REMBG_HOME"] = str(Path(__file__).resolve().parent)

logger = logging.getLogger("photoshot.matting")
app = FastAPI(title="AI照相馆本地抠图服务", docs_url=None, redoc_url=None)
session = new_session(ENGINE)
_inference_lock = threading.Lock()


def _to_rgb(image: Image.Image) -> Image.Image:
    if image.mode in ("RGBA", "LA") or "transparency" in image.info:
        rgba = image.convert("RGBA")
        background = Image.new("RGB", rgba.size, (255, 255, 255))
        background.paste(rgba, mask=rgba.getchannel("A"))
        return background
    return image.convert("RGB")


def _limit_size(image: Image.Image) -> Image.Image:
    width, height = image.size
    longest = max(width, height)
    if longest <= MAX_SIDE:
        return image
    scale = MAX_SIDE / float(longest)
    size = (max(1, round(width * scale)), max(1, round(height * scale)))
    return image.resize(size, Image.Resampling.LANCZOS)


@app.get("/health")
def health():
    return {
        "status": "ok",
        "engine": ENGINE,
        "modelReady": True,
        "maxSide": MAX_SIDE,
        "alphaMatting": True,
    }


@app.post("/matte")
def matte(file: UploadFile = File(...)):
    raw = file.file.read(MAX_UPLOAD_BYTES + 1)
    if not raw:
        raise HTTPException(status_code=400, detail="请选择要抠图的照片")
    if len(raw) > MAX_UPLOAD_BYTES:
        raise HTTPException(status_code=413, detail="照片不能超过 10MB")

    try:
        with Image.open(BytesIO(raw)) as source:
            source.load()
            image = _limit_size(_to_rgb(ImageOps.exif_transpose(source)))
    except (UnidentifiedImageError, OSError, ValueError):
        raise HTTPException(status_code=400, detail="仅支持 JPG、PNG、WebP 图片")

    try:
        with _inference_lock:
            result = remove(image, session=session, alpha_matting=True)
    except Exception as error:
        logger.exception("人像抠图失败: %s", type(error).__name__)
        raise HTTPException(status_code=500, detail="抠图处理失败，请稍后重试")

    buffer = BytesIO()
    result.save(buffer, format="PNG", optimize=True)
    return Response(
        content=buffer.getvalue(),
        media_type="image/png",
        headers={"X-Matting-Engine": ENGINE},
    )
