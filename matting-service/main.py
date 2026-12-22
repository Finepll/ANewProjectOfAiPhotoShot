from io import BytesIO
from fastapi import FastAPI, File, UploadFile
from fastapi.responses import Response
from PIL import Image
import os
from pathlib import Path

from rembg import remove, new_session

os.environ["REMBG_HOME"] = str(Path(__file__).resolve().parent)

app = FastAPI()
session = new_session("u2net_human_seg")

@app.post("/matte")
async def matte(file: UploadFile = File(...)):
    image = Image.open(BytesIO(await file.read())).convert("RGB")
    result = remove(image, session=session, alpha_matting=True)
    buffer = BytesIO()
    result.save(buffer, format="PNG")
    return Response(buffer.getvalue(), media_type="image/png")
