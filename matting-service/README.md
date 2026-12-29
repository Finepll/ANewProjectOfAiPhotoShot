# 本地人像抠图与照片质检服务

基于 FastAPI + rembg（`u2net_human_seg`）+ OpenCV 的电脑本机视觉微服务。它只在本机内存中处理照片：抠图接口返回透明 PNG，质检接口返回人数、清晰度与曝光指标，**不写数据库、不写 OSS、不持久化图片**。

## 准备模型与依赖

Python 依赖见 `requirements.txt`（含 `opencv-python-headless` 与 `numpy`）。在本机虚拟环境安装：

```powershell
cd matting-service
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
```

抠图模型不随 Git 提交，需放在：

```text
matting-service/models/u2net_human_seg/u2net_human_seg.onnx
```

`main.py` 会把 `REMBG_HOME` 指向 `matting-service/`，因此不会再次下载到用户目录。人脸检测使用 OpenCV 自带的 `haarcascade_frontalface_alt2.xml`，无需额外下载权重。

## 启动

```powershell
cd matting-service
.\.venv\Scripts\uvicorn.exe main:app --host 127.0.0.1 --port 5001
```

健康检查：

```powershell
Invoke-RestMethod http://127.0.0.1:5001/health
```

接口：

- `GET /health`：返回抠图引擎、模型就绪状态、尺寸限制，以及 `qualityReady`、`qualityEngine`、`qualityDetector`；
- `POST /matte`：multipart 字段 `file`，支持 JPG / PNG / WebP，返回 RGBA PNG；
- `POST /quality`：multipart 字段 `file`，返回照片质检 JSON。

## 照片质检（`POST /quality`）

响应字段：

```json
{
  "faceCount": 1,
  "multiFace": false,
  "blurScore": 120.8,
  "sharpness": "clear",
  "brightness": 194.5,
  "exposure": "normal",
  "passed": true,
  "issues": [],
  "width": 720,
  "height": 960
}
```

判定口径：

- 人脸检测：Haar Cascade `haarcascade_frontalface_alt2.xml`，分析时最长边缩至 800px；仅返回人脸框数量，不做身份识别、人脸比对或活体检测；
- 清晰度：灰度图 Laplacian 方差 `blurScore`，`>= 45` 为 `clear`，`>= 15` 为 `slightly_blurry`，否则为 `blurry`；
- 曝光：灰度均值 `brightness`，`< 65` 为 `dark`，`> 225` 或高光像素占比 `>= 78%` 为 `bright`，其余为 `normal`；
- `passed` 仅在无问题时为 `true`；`issues` 可能包含 `NO_FACE`、`MULTI_FACE`、`TOO_DARK`、`TOO_BRIGHT`、`SLIGHTLY_BLURRY`、`BLURRY`。

该服务是轻量质检与构图辅助，不构成专业摄影质量认证。

## 限制与边界

- 单文件上限 10MB，长边超过 1600px 时等比缩小；
- 自动修正手机照片 EXIF 方向；
- 抠图推理串行执行，避免多个请求同时占用大量内存；
- 底图 `photoshot-assets` 是公共素材桶，本服务不会写入其中；
- 这是电脑本机 Python 服务，不是微信小程序端侧模型。小程序经 Spring Boot 代理调用时会通过局域网把照片送到电脑本机，虽不上云、不落库，但不能描述为“照片不出设备”。
