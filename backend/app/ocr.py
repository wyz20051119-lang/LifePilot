"""High-performance pluggable OCR engine (Baidu Cloud Free-Tier Location OCR / In-Memory RapidOCR / WinRT / Tesseract)."""
from __future__ import annotations

import base64
import hashlib
import importlib.util
import os
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
from collections import OrderedDict
from functools import lru_cache
from io import BytesIO
from pathlib import Path
from typing import Any

import httpx

MIME_SUFFIX = {
    'image/png': '.png',
    'image/jpeg': '.jpg',
    'image/webp': '.webp',
}

WIN_OCR_SCRIPT = Path(__file__).resolve().parent / 'win_ocr.ps1'
CJK_CHARS = r'\u4e00-\u9fff\u3000-\u303f\uff00-\uffef'
_CJK_SPACE_RE = re.compile(rf'(?<=[{CJK_CHARS}])\s+(?=[{CJK_CHARS}])')
_CJK_PUNCT_SPACE_LEFT_RE = re.compile(r'\s+(?=[，。；：！？、）】》])')
_CJK_PUNCT_SPACE_RIGHT_RE = re.compile(r'(?<=[（【《：；，。])\s+')
_DIGIT_CN_ONE_HYPHEN_RE = re.compile(r'(?<=\d)\s*[一—–~～]\s*(?=\d)')
_DIGIT_COLON_RE = re.compile(r'(?<=\d)\s*：\s*(?=\d)')
_FULLWIDTH_TRANS = str.maketrans('０１２３４５６７８９', '0123456789')

_CACHE_LOCK = threading.Lock()
_OCR_BOX_CACHE: OrderedDict[str, tuple[list[dict], tuple[int, int] | None, str | None, str | None]] = OrderedDict()
_MAX_OCR_CACHE = 24

_BAIDU_TOKEN_CACHE: dict[str, Any] = {'key': '', 'token': '', 'expires_at': 0.0}
_HTTP_CLIENT: httpx.Client | None = None


def _shared_http_client() -> httpx.Client:
    global _HTTP_CLIENT
    if _HTTP_CLIENT is None or _HTTP_CLIENT.is_closed:
        _HTTP_CLIENT = httpx.Client(timeout=15.0)
    return _HTTP_CLIENT


def normalize_ocr_text(raw: str) -> str:
    """Clean CJK inter-character spaces, full-width digits, and common timetable OCR typos."""
    if not raw:
        return ''
    cleaned_lines: list[str] = []
    for line in raw.replace('\r\n', '\n').replace('\r', '\n').split('\n'):
        text = line.translate(_FULLWIDTH_TRANS).strip()
        if not text:
            continue
        text = _CJK_SPACE_RE.sub('', text)
        text = _CJK_PUNCT_SPACE_LEFT_RE.sub('', text)
        text = _CJK_PUNCT_SPACE_RIGHT_RE.sub('', text)
        text = _DIGIT_CN_ONE_HYPHEN_RE.sub('-', text)
        text = _DIGIT_COLON_RE.sub(':', text)
        # Common timetable OCR character confusions
        text = text.replace('呈期', '星期').replace('星明', '星期').replace('礼拜', '星期')
        text = re.sub(r'(?<=第)[lI|](?=[-–~]\d)', '1', text)
        text = re.sub(r'^[lI|](?=[-–~]\d\s*节)', '1', text)
        text = re.sub(r'[ \t]{2,}', ' ', text).strip()
        if text:
            cleaned_lines.append(text)
    return '\n'.join(cleaned_lines)


def _ocr_enabled_by_env() -> bool:
    return os.environ.get('OCR_ENABLED', 'true').strip().lower() not in ('0', 'false', 'off', 'no')


def is_baidu_ocr_configured() -> bool:
    return bool(os.environ.get('BAIDU_OCR_API_KEY', '').strip() and os.environ.get('BAIDU_OCR_SECRET_KEY', '').strip())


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
    if is_baidu_ocr_configured():
        return 'baidu-ocr'
    if importlib.util.find_spec('rapidocr_onnxruntime') is not None:
        return 'rapidocr'
    if _detect_windows_ocr_available():
        return 'windows-ocr'
    if shutil.which('tesseract'):
        return 'tesseract'
    return None


def is_ocr_available() -> bool:
    return available_ocr_engine() is not None


@lru_cache(maxsize=1)
def _rapidocr_singleton():
    from rapidocr_onnxruntime import RapidOCR  # type: ignore

    return RapidOCR()


def _get_rapidocr_engine():
    return _rapidocr_singleton()


def _prepare_pil_image(raw_bytes: bytes, enhance_timetable: bool = False):
    """Decode, auto-orient, invert dark-mode timetables, resize to optimal OCR band, and sharpen."""
    from PIL import Image, ImageEnhance, ImageFilter, ImageOps, ImageStat  # type: ignore

    with Image.open(BytesIO(raw_bytes)) as src_img:
        img = ImageOps.exif_transpose(src_img)
        if img.mode != 'RGB':
            img = img.convert('RGB')
        w, h = img.size
        if enhance_timetable and w > 0 and h > 0:
            # Invert dark-mode app screenshots (e.g., dark WakeUp / system theme) so black-on-white text detectors excel
            gray_mean = ImageStat.Stat(img.convert('L')).mean[0]
            if gray_mean < 90:
                img = ImageOps.invert(img)

            # Resize into optimal [1500, 2100] width band: upscale small images, cap huge 4K images for speed
            resampling = getattr(Image, 'Resampling', Image).LANCZOS
            if w < 1500:
                scale = min(2.5, 1500.0 / w)
                img = img.resize((int(round(w * scale)), int(round(h * scale))), resampling)
            elif w > 2150:
                scale = 2000.0 / w
                img = img.resize((int(round(w * scale)), int(round(h * scale))), resampling)
            w, h = img.size

            img = ImageOps.autocontrast(img, cutoff=1)
            img = ImageEnhance.Contrast(img).enhance(1.18)
            img = img.filter(ImageFilter.UnsharpMask(radius=1.3, percent=140, threshold=2))
        return img, (w, h)


def preprocess_image_bytes(raw_bytes: bytes, enhance_timetable: bool = False) -> tuple[bytes, tuple[int, int] | None]:
    """Backwards-compatible byte preprocessor for file/cloud OCR and unit tests."""
    try:
        img, size = _prepare_pil_image(raw_bytes, enhance_timetable=enhance_timetable)
        if enhance_timetable:
            out = BytesIO()
            img.save(out, format='JPEG', quality=92, optimize=True)
            return out.getvalue(), size
        return raw_bytes, size
    except Exception:
        return raw_bytes, None


def _quads_to_boxes(result: list[Any], min_conf: float = 0.45) -> list[dict]:
    boxes: list[dict] = []
    for item in result:
        if len(item) < 2 or not item[1]:
            continue
        conf = float(item[2]) if len(item) >= 3 and item[2] is not None else 1.0
        if conf < min_conf:
            continue
        text = normalize_ocr_text(str(item[1]))
        if not text:
            continue
        quad = item[0]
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
            'w': max(1.0, x_max - x_min),
            'h': max(1.0, y_max - y_min),
            'conf': conf,
        })
    return boxes


def _run_rapidocr_in_memory(pil_img) -> list[dict]:
    """Zero-disk in-memory NumPy inference via RapidOCR."""
    import numpy as np  # type: ignore

    arr = np.asarray(pil_img)
    engine = _get_rapidocr_engine()
    result, _ = engine(arr)
    return _quads_to_boxes(result or [])


def _run_rapidocr_boxes(image_path: str) -> list[dict]:
    engine = _get_rapidocr_engine()
    result, _ = engine(image_path)
    return _quads_to_boxes(result or [])


def _get_baidu_access_token(api_key: str, secret_key: str) -> str | None:
    cache_id = f'{api_key}:{secret_key[:6]}'
    now = time.time()
    if _BAIDU_TOKEN_CACHE['key'] == cache_id and _BAIDU_TOKEN_CACHE['token'] and now < _BAIDU_TOKEN_CACHE['expires_at']:
        return _BAIDU_TOKEN_CACHE['token']
    try:
        resp = _shared_http_client().post(
            'https://aip.baidubce.com/oauth/2.0/token',
            params={
                'grant_type': 'client_credentials',
                'client_id': api_key,
                'client_secret': secret_key,
            },
        )
        resp.raise_for_status()
        data = resp.json()
        token = data.get('access_token')
        if token:
            _BAIDU_TOKEN_CACHE['key'] = cache_id
            _BAIDU_TOKEN_CACHE['token'] = token
            _BAIDU_TOKEN_CACHE['expires_at'] = now + float(data.get('expires_in', 2592000)) - 300
            return token
    except Exception:
        return None
    return None


def _run_baidu_location_ocr(img_bytes: bytes) -> tuple[list[dict], str] | None:
    """Call Baidu AI Cloud Free-Quota High-Precision / General Location OCR API."""
    api_key = os.environ.get('BAIDU_OCR_API_KEY', '').strip()
    secret_key = os.environ.get('BAIDU_OCR_SECRET_KEY', '').strip()
    if not (api_key and secret_key):
        return None
    token = _get_baidu_access_token(api_key, secret_key)
    if not token:
        return None
    b64 = base64.b64encode(img_bytes).decode('ascii')
    client = _shared_http_client()
    for endpoint, name in (
        ('https://aip.baidubce.com/rest/2.0/ocr/v1/accurate', 'baidu-accurate-ocr'),
        ('https://aip.baidubce.com/rest/2.0/ocr/v1/general', 'baidu-general-ocr'),
    ):
        try:
            resp = client.post(
                endpoint,
                params={'access_token': token},
                data={'image': b64, 'recognize_granularity': 'big', 'detect_direction': 'true'},
            )
            resp.raise_for_status()
            payload = resp.json()
            if payload.get('error_code'):
                continue
            words = payload.get('words_result') or []
            boxes: list[dict] = []
            for w_item in words:
                txt = normalize_ocr_text(str(w_item.get('words') or ''))
                loc = w_item.get('location') or {}
                if not txt or 'left' not in loc:
                    continue
                x_min = float(loc['left'])
                y_min = float(loc['top'])
                w = max(1.0, float(loc.get('width', 10)))
                h = max(1.0, float(loc.get('height', 10)))
                x_max = x_min + w
                y_max = y_min + h
                conf = float((w_item.get('probability') or {}).get('average', 0.96))
                boxes.append({
                    'text': txt,
                    'x_min': x_min,
                    'y_min': y_min,
                    'x_max': x_max,
                    'y_max': y_max,
                    'cx': x_min + w / 2.0,
                    'cy': y_min + h / 2.0,
                    'w': w,
                    'h': h,
                    'conf': conf,
                })
            if boxes:
                return boxes, name
        except Exception:
            continue
    return None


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
    """Run cloud/local OCR with in-memory preprocessing & SHA-256 caching; returns (boxes, img_size, cleaned_text, engine_name)."""
    engine = available_ocr_engine()
    if not engine or not image_data:
        return [], None, None, None

    try:
        raw_bytes = base64.b64decode(image_data)
    except Exception:
        return [], None, None, engine

    digest = hashlib.sha256(raw_bytes).hexdigest()[:24]
    cache_key = f'{engine}|{"enh" if enhance_timetable else "raw"}|{digest}'
    with _CACHE_LOCK:
        cached = _OCR_BOX_CACHE.get(cache_key)
        if cached is not None:
            _OCR_BOX_CACHE.move_to_end(cache_key)
            boxes_c, size_c, text_c, eng_c = cached
            return [dict(b) for b in boxes_c], size_c, text_c, eng_c

    def _store(res: tuple[list[dict], tuple[int, int] | None, str | None, str | None]):
        with _CACHE_LOCK:
            _OCR_BOX_CACHE[cache_key] = res
            if len(_OCR_BOX_CACHE) > _MAX_OCR_CACHE:
                _OCR_BOX_CACHE.popitem(last=False)
        return res

    pil_img = None
    img_size: tuple[int, int] | None = None
    try:
        pil_img, img_size = _prepare_pil_image(raw_bytes, enhance_timetable=enhance_timetable)
    except Exception:
        pil_img = None

    # 1. Free-tier Baidu High-Precision Location OCR (if configured, with automatic fallback to local RapidOCR)
    if is_baidu_ocr_configured():
        out_buf = BytesIO()
        if pil_img is not None:
            pil_img.save(out_buf, format='JPEG', quality=90)
            cloud_bytes = out_buf.getvalue()
        else:
            cloud_bytes = raw_bytes
        baidu_hit = _run_baidu_location_ocr(cloud_bytes)
        if baidu_hit:
            boxes, b_name = baidu_hit
            cleaned = normalize_ocr_text('\n'.join(b['text'] for b in boxes))
            return _store((boxes, img_size, cleaned or None, b_name))

    # 2. Fast zero-disk in-memory RapidOCR
    if importlib.util.find_spec('rapidocr_onnxruntime') is not None and pil_img is not None:
        try:
            boxes = _run_rapidocr_in_memory(pil_img)
            cleaned = normalize_ocr_text('\n'.join(b['text'] for b in boxes))
            return _store((boxes, img_size, cleaned or None, 'rapidocr'))
        except Exception:
            pass

    # 3. Subprocess fallback (Windows WinRT OCR / Tesseract)
    suffix = MIME_SUFFIX.get(image_mime, '.png')
    tmp_path: str | None = None
    try:
        with tempfile.NamedTemporaryFile(suffix=suffix, delete=False) as tmp:
            if pil_img is not None and enhance_timetable:
                pil_img.save(tmp, format='PNG')
            else:
                tmp.write(raw_bytes)
            tmp_path = tmp.name

        if importlib.util.find_spec('rapidocr_onnxruntime') is not None:
            boxes = _run_rapidocr_boxes(tmp_path)
            cleaned = normalize_ocr_text('\n'.join(b['text'] for b in boxes))
            return _store((boxes, img_size, cleaned or None, 'rapidocr'))
        if _detect_windows_ocr_available():
            raw_text = _run_windows_ocr(tmp_path)
            used_eng = 'windows-ocr'
        else:
            raw_text = _run_tesseract(tmp_path)
            used_eng = 'tesseract'
        cleaned = normalize_ocr_text(raw_text)
        return _store(([], img_size, cleaned or None, used_eng))
    except Exception:
        return [], img_size, None, engine
    finally:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except OSError:
                pass


def extract_text_from_image(image_data: str, image_mime: str) -> tuple[str | None, str | None]:
    """Run OCR on a Base64-encoded image and return (cleaned_text, engine_name)."""
    _, _, cleaned, engine = extract_boxes_from_image(image_data, image_mime, enhance_timetable=False)
    return cleaned, engine
