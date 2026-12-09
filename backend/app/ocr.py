"""Pluggable local OCR engine (RapidOCR / Windows native WinRT OCR / Tesseract) with CJK normalization."""
from __future__ import annotations

import base64
import importlib.util
import os
import re
import shutil
import subprocess
import sys
import tempfile
from functools import lru_cache
from pathlib import Path

MIME_SUFFIX = {
    'image/png': '.png',
    'image/jpeg': '.jpg',
    'image/webp': '.webp',
}

WIN_OCR_SCRIPT = Path(__file__).resolve().parent / 'win_ocr.ps1'
CJK_CHARS = r'\u4e00-\u9fff\u3000-\u303f\uff00-\uffef'
_CJK_SPACE_RE = re.compile(rf'(?<=[{CJK_CHARS}])\s+(?=[{CJK_CHARS}])')
_CJK_PUNCT_SPACE_LEFT_RE = re.compile(rf'\s+(?=[，。；：！？、）】》])')
_CJK_PUNCT_SPACE_RIGHT_RE = re.compile(rf'(?<=[（【《：；，。])\s+')
_DIGIT_CN_ONE_HYPHEN_RE = re.compile(r'(?<=\d)\s*一\s*(?=\d)')


def normalize_ocr_text(raw: str) -> str:
    """Clean CJK inter-character spaces and common OCR artifacts while keeping line structure."""
    if not raw:
        return ''
    cleaned_lines: list[str] = []
    for line in raw.replace('\r\n', '\n').replace('\r', '\n').split('\n'):
        text = line.strip()
        if not text:
            continue
        text = _CJK_SPACE_RE.sub('', text)
        text = _CJK_PUNCT_SPACE_LEFT_RE.sub('', text)
        text = _CJK_PUNCT_SPACE_RIGHT_RE.sub('', text)
        text = _DIGIT_CN_ONE_HYPHEN_RE.sub('-', text)
        text = re.sub(r'[ \t]{2,}', ' ', text).strip()
        if text:
            cleaned_lines.append(text)
    return '\n'.join(cleaned_lines)


def _ocr_enabled_by_env() -> bool:
    return os.environ.get('OCR_ENABLED', 'true').strip().lower() not in ('0', 'false', 'off', 'no')


@lru_cache(maxsize=1)
def _detect_windows_ocr_available() -> bool:
    if sys.platform != 'win32' or not WIN_OCR_SCRIPT.exists():
        return False
    ps = shutil.which('powershell') or shutil.which('powershell.exe')
    if not ps:
        return False
    try:
        res = subprocess.run(
            [
                ps, '-NoProfile', '-Command',
                'Add-Type -AssemblyName System.Runtime.WindowsRuntime; '
                '[void][Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType=WindowsRuntime]; '
                'if ([Windows.Media.Ocr.OcrEngine]::AvailableRecognizerLanguages.Count -gt 0) { exit 0 } else { exit 1 }',
            ],
            stdin=subprocess.DEVNULL,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=6,
        )
        return res.returncode == 0
    except Exception:
        return False


def available_ocr_engine() -> str | None:
    if not _ocr_enabled_by_env():
        return None
    if importlib.util.find_spec('rapidocr_onnxruntime') is not None:
        return 'rapidocr'
    if _detect_windows_ocr_available():
        return 'windows-ocr'
    if shutil.which('tesseract'):
        return 'tesseract'
    return None


def is_ocr_available() -> bool:
    return available_ocr_engine() is not None


def _get_rapidocr_engine():
    return _rapidocr_singleton()


@lru_cache(maxsize=1)
def _rapidocr_singleton():
    from rapidocr_onnxruntime import RapidOCR  # type: ignore

    return RapidOCR()


def preprocess_image_bytes(raw_bytes: bytes, enhance_timetable: bool = False) -> tuple[bytes, tuple[int, int] | None]:
    """Optionally auto-orient, upscale small screenshots, and enhance contrast/sharpness for OCR."""
    try:
        from io import BytesIO
        from PIL import Image, ImageEnhance, ImageOps  # type: ignore

        with Image.open(BytesIO(raw_bytes)) as img:
            img = ImageOps.exif_transpose(img)
            if img.mode != 'RGB':
                img = img.convert('RGB')
            w, h = img.size
            if enhance_timetable:
                # Upscale small/compressed timetable screenshots so dense Chinese text is crisp
                min_target_w = 1500
                if w < min_target_w and w > 0:
                    scale = min(2.5, min_target_w / w)
                    nw, nh = int(round(w * scale)), int(round(h * scale))
                    resampling = getattr(Image, 'Resampling', Image).LANCZOS
                    img = img.resize((nw, nh), resampling)
                    w, h = img.size
                img = ImageEnhance.Contrast(img).enhance(1.22)
                img = ImageEnhance.Sharpness(img).enhance(1.35)
                out = BytesIO()
                img.save(out, format='PNG')
                return out.getvalue(), (w, h)
            return raw_bytes, (w, h)
    except Exception:
        return raw_bytes, None


def _run_rapidocr_boxes(image_path: str) -> list[dict]:
    engine = _get_rapidocr_engine()
    result, _ = engine(image_path)
    if not result:
        return []
    boxes: list[dict] = []
    for item in result:
        if len(item) < 2 or not item[1]:
            continue
        quad = item[0]
        text = normalize_ocr_text(str(item[1]))
        if not text:
            continue
        conf = float(item[2]) if len(item) >= 3 and item[2] is not None else 1.0
        xs = [float(pt[0]) for pt in quad]
        ys = [float(pt[1]) for pt in quad]
        x_min, x_max = min(xs), max(xs)
        y_min, y_max = min(ys), max(ys)
        boxes.append({
            'text': text,
            'x_min': x_min,
            'y_min': y_min,
            'x_max': x_max,
            'y_max': y_max,
            'cx': (x_min + x_max) / 2.0,
            'cy': (y_min + y_max) / 2.0,
            'conf': conf,
        })
    return boxes


def _run_rapidocr(image_path: str) -> str:
    boxes = _run_rapidocr_boxes(image_path)
    return '\n'.join(b['text'] for b in boxes)


def _run_windows_ocr(image_path: str) -> str:
    ps = shutil.which('powershell') or shutil.which('powershell.exe')
    if not ps:
        raise RuntimeError('PowerShell unavailable for Windows OCR')
    res = subprocess.run(
        [ps, '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', str(WIN_OCR_SCRIPT), '-ImagePath', image_path],
        stdin=subprocess.DEVNULL,
        capture_output=True,
        encoding='utf-8',
        errors='replace',
        timeout=15,
    )
    if res.returncode != 0:
        raise RuntimeError(res.stderr.strip() or 'Windows OCR failed')
    return res.stdout


def _run_tesseract(image_path: str) -> str:
    exe = shutil.which('tesseract')
    if not exe:
        raise RuntimeError('tesseract unavailable')
    res = subprocess.run(
        [exe, image_path, 'stdout', '-l', 'chi_sim+eng'],
        stdin=subprocess.DEVNULL,
        capture_output=True,
        encoding='utf-8',
        errors='replace',
        timeout=15,
    )
    if res.returncode != 0:
        raise RuntimeError(res.stderr.strip() or 'tesseract failed')
    return res.stdout


def extract_boxes_from_image(
    image_data: str,
    image_mime: str,
    enhance_timetable: bool = True,
) -> tuple[list[dict], tuple[int, int] | None, str | None, str | None]:
    """Run local OCR with optional preprocessing and return (boxes, img_size, cleaned_text, engine_name)."""
    engine = available_ocr_engine()
    if not engine or not image_data:
        return [], None, None, None

    try:
        raw_bytes = base64.b64decode(image_data)
    except Exception:
        return [], None, None, engine

    processed_bytes, img_size = preprocess_image_bytes(raw_bytes, enhance_timetable=enhance_timetable)
    suffix = '.png' if enhance_timetable and processed_bytes is not raw_bytes else MIME_SUFFIX.get(image_mime, '.png')
    tmp_path: str | None = None
    try:
        with tempfile.NamedTemporaryFile(suffix=suffix, delete=False) as tmp:
            tmp.write(processed_bytes)
            tmp_path = tmp.name

        if engine == 'rapidocr':
            boxes = _run_rapidocr_boxes(tmp_path)
            cleaned = normalize_ocr_text('\n'.join(b['text'] for b in boxes))
            return boxes, img_size, (cleaned or None), engine
        if engine == 'windows-ocr':
            raw_text = _run_windows_ocr(tmp_path)
        else:
            raw_text = _run_tesseract(tmp_path)

        cleaned = normalize_ocr_text(raw_text)
        return [], img_size, (cleaned or None), engine
    except Exception:
        return [], img_size, None, engine
    finally:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except OSError:
                pass


def extract_text_from_image(image_data: str, image_mime: str) -> tuple[str | None, str | None]:
    """Run local OCR on a Base64-encoded image and return (cleaned_text, engine_name)."""
    _, _, cleaned, engine = extract_boxes_from_image(image_data, image_mime, enhance_timetable=False)
    return cleaned, engine
