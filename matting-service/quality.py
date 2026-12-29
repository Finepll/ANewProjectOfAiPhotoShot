import math
import threading
from pathlib import Path

import cv2
import numpy as np
from PIL import Image

QUALITY_MAX_SIDE = 800
FACE_CASCADE_NAME = "haarcascade_frontalface_alt2.xml"
PROFILE_CASCADE_NAME = "haarcascade_profileface.xml"
YUNET_MODEL_NAME = "face_detection_yunet_2023mar.onnx"
YUNET_MODEL_PATH = (
    Path(__file__).resolve().parent / "models" / "face_detection_yunet" / YUNET_MODEL_NAME
)
YUNET_SCORE_THRESHOLD = 0.6
CLEAR_BLUR_THRESHOLD = 45.0
SLIGHTLY_BLURRY_THRESHOLD = 15.0
DARK_BRIGHTNESS_THRESHOLD = 65.0
BRIGHT_BRIGHTNESS_THRESHOLD = 225.0
BRIGHT_HIGHLIGHT_RATIO = 0.78
MAX_ROLL_DEGREES = 15.0
MAX_YAW_RATIO = 0.15
MIN_PITCH_RATIO = 0.28
MAX_PITCH_RATIO = 0.85

_face_cascade = cv2.CascadeClassifier(str(Path(cv2.data.haarcascades) / FACE_CASCADE_NAME))
_profile_cascade = cv2.CascadeClassifier(str(Path(cv2.data.haarcascades) / PROFILE_CASCADE_NAME))
_face_lock = threading.Lock()
_yunet = None
_yunet_size = None


def detector_ready() -> bool:
    return not _face_cascade.empty()


def pose_ready() -> bool:
    return YUNET_MODEL_PATH.is_file() and hasattr(cv2, "FaceDetectorYN")


def _get_yunet(width: int, height: int):
    global _yunet, _yunet_size
    if not pose_ready():
        return None
    if _yunet is None:
        _yunet = cv2.FaceDetectorYN.create(
            str(YUNET_MODEL_PATH),
            "",
            (width, height),
            YUNET_SCORE_THRESHOLD,
            0.3,
            50,
        )
        _yunet_size = (width, height)
    elif _yunet_size != (width, height):
        _yunet.setInputSize((width, height))
        _yunet_size = (width, height)
    return _yunet


def _resize_longest(image: Image.Image, max_side: int) -> Image.Image:
    width, height = image.size
    longest = max(width, height)
    if longest <= max_side:
        return image
    scale = max_side / float(longest)
    size = (max(1, round(width * scale)), max(1, round(height * scale)))
    return image.resize(size, Image.Resampling.LANCZOS)


def _detect_faces(gray: np.ndarray) -> int:
    if not detector_ready():
        raise RuntimeError("face cascade model is not ready")
    equalized = cv2.equalizeHist(gray)
    min_side = max(32, int(min(gray.shape[:2]) * 0.08))
    with _face_lock:
        faces = _face_cascade.detectMultiScale(
            equalized,
            scaleFactor=1.1,
            minNeighbors=6,
            minSize=(min_side, min_side),
        )
    return int(len(faces))


def _detect_profile(gray: np.ndarray) -> bool:
    if _profile_cascade.empty():
        return False
    equalized = cv2.equalizeHist(gray)
    height, width = gray.shape[:2]
    min_side = max(32, int(min(height, width) * 0.1))
    with _face_lock:
        faces = _profile_cascade.detectMultiScale(
            equalized,
            scaleFactor=1.1,
            minNeighbors=6,
            minSize=(min_side, min_side),
        )
        if len(faces) > 0:
            return True
        flipped = cv2.flip(equalized, 1)
        faces = _profile_cascade.detectMultiScale(
            flipped,
            scaleFactor=1.1,
            minNeighbors=6,
            minSize=(min_side, min_side),
        )
    return len(faces) > 0


def _detect_yunet_faces(rgb: np.ndarray) -> list:
    if not pose_ready():
        return []
    height, width = rgb.shape[:2]
    bgr = cv2.cvtColor(rgb, cv2.COLOR_RGB2BGR)
    with _face_lock:
        detector = _get_yunet(width, height)
        if detector is None:
            return []
        _, faces = detector.detect(bgr)
    if faces is None:
        return []
    return [row for row in faces if float(row[14]) >= YUNET_SCORE_THRESHOLD]


def _pose_from_face(row) -> dict:
    right_eye = np.array([float(row[4]), float(row[5])])
    left_eye = np.array([float(row[6]), float(row[7])])
    nose = np.array([float(row[8]), float(row[9])])
    right_mouth = np.array([float(row[10]), float(row[11])])
    left_mouth = np.array([float(row[12]), float(row[13])])

    eye_vector = left_eye - right_eye
    eye_distance = max(float(np.linalg.norm(eye_vector)), 1.0)
    roll = abs(math.degrees(math.atan2(eye_vector[1], eye_vector[0])))
    if roll > 90.0:
        roll = 180.0 - roll

    eye_mid = (left_eye + right_eye) / 2.0
    mouth_mid = (left_mouth + right_mouth) / 2.0
    face_center_x = (eye_mid[0] + mouth_mid[0]) / 2.0
    yaw_ratio = abs(nose[0] - face_center_x) / eye_distance

    mouth_eye_span = max(float(mouth_mid[1] - eye_mid[1]), 1.0)
    pitch_ratio = (nose[1] - eye_mid[1]) / mouth_eye_span

    if roll > MAX_ROLL_DEGREES:
        pose = "tilted"
    elif yaw_ratio > MAX_YAW_RATIO:
        pose = "turned"
    elif pitch_ratio < MIN_PITCH_RATIO or pitch_ratio > MAX_PITCH_RATIO:
        pose = "turned"
    else:
        pose = "frontal"

    return {
        "pose": pose,
        "roll": float(round(roll, 1)),
        "yaw": float(round(yaw_ratio, 2)),
        "pitch": float(round(pitch_ratio, 2)),
    }


def analyze_quality(image: Image.Image) -> dict:
    """Return real on-device quality metrics without storing any image data."""
    original_width, original_height = image.size
    rgb_image = image if image.mode == "RGB" else image.convert("RGB")
    analysis = _resize_longest(rgb_image, QUALITY_MAX_SIDE)
    rgb = np.asarray(analysis, dtype=np.uint8)
    gray = cv2.cvtColor(rgb, cv2.COLOR_RGB2GRAY)

    brightness = float(gray.mean())
    highlight_ratio = float(np.mean(gray >= 250))
    # Laplacian variance: higher values mean sharper edges (less blur).
    blur_score = float(cv2.Laplacian(gray, cv2.CV_64F).var())

    yunet_faces = _detect_yunet_faces(rgb)
    haar_count = _detect_faces(gray)
    if yunet_faces:
        face_count = len(yunet_faces)
    elif haar_count > 0:
        face_count = haar_count
    elif _detect_profile(gray):
        face_count = 1
    else:
        face_count = 0
    multi_face = face_count > 1

    pose = "unknown"
    roll = 0.0
    yaw = 0.0
    pitch = 0.0
    if yunet_faces:
        largest = max(yunet_faces, key=lambda row: float(row[2]) * float(row[3]))
        metrics = _pose_from_face(largest)
        pose = metrics["pose"]
        roll = metrics["roll"]
        yaw = metrics["yaw"]
        pitch = metrics["pitch"]
    elif face_count > 0:
        # Haar 检测到人脸但 YuNet 无法稳定定位五官，按非正面处理。
        pose = "turned"
    frontal = face_count == 1 and pose == "frontal"

    if blur_score >= CLEAR_BLUR_THRESHOLD:
        sharpness = "clear"
    elif blur_score >= SLIGHTLY_BLURRY_THRESHOLD:
        sharpness = "slightly_blurry"
    else:
        sharpness = "blurry"

    if brightness < DARK_BRIGHTNESS_THRESHOLD:
        exposure = "dark"
    elif brightness > BRIGHT_BRIGHTNESS_THRESHOLD or highlight_ratio >= BRIGHT_HIGHLIGHT_RATIO:
        exposure = "bright"
    else:
        exposure = "normal"

    issues = []
    if face_count == 0:
        issues.append("NO_FACE")
    elif face_count > 1:
        issues.append("MULTI_FACE")
    elif not frontal:
        issues.append("NOT_FRONTAL")
    if exposure == "dark":
        issues.append("TOO_DARK")
    elif exposure == "bright":
        issues.append("TOO_BRIGHT")
    if sharpness == "slightly_blurry":
        issues.append("SLIGHTLY_BLURRY")
    elif sharpness == "blurry":
        issues.append("BLURRY")

    return {
        "faceCount": face_count,
        "multiFace": multi_face,
        "blurScore": round(blur_score, 1),
        "sharpness": sharpness,
        "brightness": round(brightness, 1),
        "exposure": exposure,
        "frontal": frontal,
        "pose": pose,
        "roll": roll,
        "yaw": yaw,
        "pitch": pitch,
        "passed": len(issues) == 0,
        "issues": issues,
        "width": original_width,
        "height": original_height,
    }
