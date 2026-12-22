# 本地人像抠图服务

基于 FastAPI + rembg + `u2net_human_seg` 的电脑本机抠图微服务。它只在本机内存中处理照片并返回透明 PNG，**不写数据库、不写 OSS、不持久化图片**。

## 准备模型

模型不随 Git 提交，需放在：

```text
matting-service/models/u2net_human_seg/u2net_human_seg.onnx
```

`main.py` 会把 `REMBG_HOME` 指向 `matting-service/`，因此不会再次下载到用户目录。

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

- `GET /health`：返回模型与尺寸限制状态；
- `POST /matte`：multipart 字段 `file`，支持 JPG / PNG / WebP，返回 RGBA PNG。

## 限制与边界

- 单文件上限 10MB，长边超过 1600px 时等比缩小；
- 自动修正手机照片 EXIF 方向；
- 串行推理，避免多个请求同时占用大量内存；
- 底图 `photoshot-assets` 是公共素材桶，本服务不会写入其中；
- 这是电脑本机 Python 服务，不是微信小程序端侧模型。小程序经 Spring Boot 代理调用时会通过局域网把照片送到电脑本机，虽不上云、不落库，但不能描述为“照片不出设备”。
