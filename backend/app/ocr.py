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


def _run_rapidocr(image_path: str) -> str:
    from rapidocr_onnxruntime import RapidOCR  # type: ignore

    engine = RapidOCR()
    result, _ = engine(image_path)
    if not result:
        return ''
    return '\n'.join(str(item[1]) for item in result if len(item) >= 2 and item[1])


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


def extract_text_from_image(image_data: str, image_mime: str) -> tuple[str | None, str | None]:
    """Run local OCR on a Base64-encoded image and return (cleaned_text, engine_name)."""
    engine = available_ocr_engine()
    if not engine or not image_data:
        return None, None

    try:
        raw_bytes = base64.b64decode(image_data)
    except Exception:
        return None, engine

    suffix = MIME_SUFFIX.get(image_mime, '.png')
    tmp_path: str | None = None
    try:
        with tempfile.NamedTemporaryFile(suffix=suffix, delete=False) as tmp:
            tmp.write(raw_bytes)
            tmp_path = tmp.name

        if engine == 'rapidocr':
            raw_text = _run_rapidocr(tmp_path)
        elif engine == 'windows-ocr':
            raw_text = _run_windows_ocr(tmp_path)
        else:
            raw_text = _run_tesseract(tmp_path)

        cleaned = normalize_ocr_text(raw_text)
        return (cleaned or None), engine
    except Exception:
        return None, engine
    finally:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except OSError:
                pass
