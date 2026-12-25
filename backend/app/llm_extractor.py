"""兼容 `OpenAI` 接口规范的多模态大模型抽取器，包含原文证据锚点核验与多级回退流程。"""
from __future__ import annotations

import json
import os
import re
from datetime import datetime
from typing import Any
from zoneinfo import ZoneInfo

import httpx

from . import ocr, parser
from .rhythm import is_local_only_privacy_enabled

WEEKDAY_NAMES = ('星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日')
VAGUE_TIME_MARKERS = ('前后', '左右', '大概', '有空', '改天', '随时', '抽空')
STRICT_DEADLINE_MARKERS = ('前', '截止', '最晚', '不晚于', '之前')


def _env(name: str) -> str:
    return os.environ.get(name, '').strip()


def is_llm_configured() -> bool:
    if is_local_only_privacy_enabled():
        return False
    return bool(_env('LLM_API_KEY') and _env('LLM_BASE_URL') and _env('LLM_MODEL'))


def current_llm_model() -> str | None:
    return _env('LLM_MODEL') or None


def current_vision_model() -> str | None:
    return _env('LLM_VISION_MODEL') or _env('LLM_MODEL') or None


def is_vision_configured() -> bool:
    """判断当前环境变量是否已配置支持图像输入的视觉大模型。"""
    if _env('LLM_VISION_MODEL'):
        return bool((_env('LLM_VISION_API_KEY') or _env('LLM_API_KEY')) and (_env('LLM_VISION_BASE_URL') or _env('LLM_BASE_URL')))
    model = (_env('LLM_MODEL') or '').lower()
    if not is_llm_configured():
        return False
    # `DeepSeek` 官方 `deepseek-chat` 与 `deepseek-reasoner` 仅支持纯文本，未单独配置 `LLM_VISION_MODEL` 时返回 `False`
    if model in ('deepseek-chat', 'deepseek-reasoner'):
        return False
    return True


def active_extractor_name() -> str:
    return 'llm-multimodal-v1' if is_llm_configured() else 'rules-v1'


def _normalize_match(value: str) -> str:
    return re.sub(r'[\s，,。；;：:！!？?、"\'“”‘’（）()\[\]【】]', '', value).lower()


def _parse_json_payload(raw: str) -> Any:
    """剥离大模型可能输出的 `Markdown` 代码块围栏，截取最外层 `JSON` 对象或数组并解析。"""
    cleaned = raw.strip()
    fence = re.search(r'```(?:json)?\s*([\s\S]*?)```', cleaned, re.IGNORECASE)
    if fence:
        cleaned = fence.group(1).strip()
    try:
        return json.loads(cleaned)
    except json.JSONDecodeError:
        start = cleaned.find('{')
        end = cleaned.rfind('}')
        if start != -1 and end > start:
            return json.loads(cleaned[start:end + 1])
        arr_start = cleaned.find('[')
        arr_end = cleaned.rfind(']')
        if arr_start != -1 and arr_end > arr_start:
            return json.loads(cleaned[arr_start:arr_end + 1])
        raise


def _sanitize_tags(value: Any) -> list[str]:
    if not isinstance(value, list):
        return []
    result: list[str] = []
    for item in value:
        if not isinstance(item, str):
            continue
        tag = item.strip()[:20]
        if tag and tag not in result:
            result.append(tag)
        if len(result) >= 5:
            break
    return result


def _sanitize_deadline(value: Any) -> tuple[str | None, str | None]:
    if value is None or value == '':
        return None, None
    if not isinstance(value, str):
        return None, '模型解析的截止时间格式无效，已置空待核对'
    try:
        parsed = datetime.fromisoformat(value.strip())
    except ValueError:
        return None, '模型解析的截止时间格式无效，已置空待核对'
    if parsed.tzinfo is None:
        return None, '模型解析的截止时间缺少时区信息，已置空待核对'
    return parsed.isoformat(), None


def ground_and_validate_candidates(
    raw_candidates: list[dict[str, Any]],
    source_text: str,
    *,
    has_image: bool = False,
) -> list[dict[str, Any]]:
    """校验大模型输出字段取值范围并比对原文证据片段，抑制虚构事项与模糊截止时间误判。"""
    normalized_source = _normalize_match(source_text)
    fragments = [part.strip() for part in re.split(r'[。；;\n]+', source_text) if part.strip()]
    grounded: list[dict[str, Any]] = []

    for raw in raw_candidates:
        if not isinstance(raw, dict):
            continue
        title = str(raw.get('title') or '').strip()[:200]
        if not title:
            continue

        location_raw = raw.get('location')
        location = str(location_raw).strip()[:200] if isinstance(location_raw, str) and location_raw.strip() else None

        duration_raw = raw.get('duration_minutes')
        duration: int | None = None
        if isinstance(duration_raw, bool):
            duration = None
        elif isinstance(duration_raw, (int, float)) and 1 <= int(duration_raw) <= 1440:
            duration = int(duration_raw)
        elif isinstance(duration_raw, str) and duration_raw.strip().isdecimal():
            parsed_min = int(duration_raw.strip())
            if 1 <= parsed_min <= 1440:
                duration = parsed_min

        priority_raw = str(raw.get('priority') or 'normal').strip().lower()
        priority = priority_raw if priority_raw in ('low', 'normal', 'high') else 'normal'

        notes_raw = raw.get('notes')
        notes = str(notes_raw).strip()[:4000] if isinstance(notes_raw, str) else ''
        tags = _sanitize_tags(raw.get('tags'))

        deadline, deadline_warning = _sanitize_deadline(raw.get('deadline'))

        evidence = str(raw.get('evidence') or '').strip()[:500]
        if not evidence:
            evidence = source_text.strip()[:200] or title

        orig_time_raw = raw.get('original_time_expression')
        original_time_expression = (
            str(orig_time_raw).strip()[:200]
            if isinstance(orig_time_raw, str) and orig_time_raw.strip()
            else evidence
        )

        confidence_raw = raw.get('confidence')
        confidence: float | None = None
        if isinstance(confidence_raw, (int, float)) and not isinstance(confidence_raw, bool):
            confidence = round(max(0.0, min(1.0, float(confidence_raw))), 2)

        uncertainties: list[str] = []
        raw_unc = raw.get('uncertainties')
        if isinstance(raw_unc, list):
            for item in raw_unc:
                text_item = str(item).strip()
                if text_item and text_item not in uncertainties:
                    uncertainties.append(text_item)

        if deadline_warning and deadline_warning not in uncertainties:
            uncertainties.append(deadline_warning)

        # 纯文本来源下核对证据片段是否真实存在于原文中
        evidence_grounded = True
        if not has_image and normalized_source:
            norm_ev = _normalize_match(evidence)
            if not norm_ev or norm_ev not in normalized_source:
                # 证据未直接命中时先尝试匹配包含候选标题的原句，仍未命中再降级置信度并提示人工核对
                matched_frag = next(
                    (frag for frag in fragments if _normalize_match(title) and _normalize_match(title) in _normalize_match(frag)),
                    None,
                )
                if matched_frag:
                    evidence = matched_frag
                else:
                    evidence_grounded = False
                    note = '证据锚点未在原文精确匹配，请人工核对'
                    if note not in uncertainties:
                        uncertainties.append(note)
                    if confidence is not None:
                        confidence = min(confidence, 0.5)

        # 原文含有“左右/大概/有空”等模糊时间词且无明确截止词时，限制置信度并标记待确认
        time_scope = f'{original_time_expression} {evidence}'
        if deadline and any(marker in time_scope for marker in VAGUE_TIME_MARKERS) and not any(
            strict in time_scope for strict in STRICT_DEADLINE_MARKERS
        ):
            vague_note = '原文时间偏模糊，请确认是否为严格截止时间'
            if vague_note not in uncertainties:
                uncertainties.append(vague_note)
            if confidence is not None:
                confidence = min(confidence, 0.65)

        for label, value in [
            ('截止时间待确认', deadline),
            ('地点待确认', location),
            ('预计耗时待确认', duration),
        ]:
            if value is None and label not in uncertainties:
                uncertainties.append(label)

        grounded.append(
            dict(
                title=title,
                deadline=deadline,
                location=location,
                duration_minutes=duration,
                priority=priority,
                notes=notes,
                tags=tags,
                evidence=evidence,
                original_time_expression=original_time_expression,
                confidence=confidence,
                evidence_grounded=evidence_grounded,
                uncertainties=uncertainties,
            )
        )
    return grounded


def _build_prompts(text: str, anchor: datetime, timezone: str, has_image: bool) -> tuple[str, str]:
    """根据基准时间与是否含截图构造反虚构系统提示词与用户输入正文。"""
    local_anchor = anchor.astimezone(ZoneInfo(timezone))
    weekday = WEEKDAY_NAMES[local_anchor.weekday()]
    system_prompt = (
        '你是「拾序 LifePilot」的生活事务结构化抽取引擎。'
        '你的任务是从用户主动提交的聊天记录、通知文本或截图中，提取可执行的待办候选任务。'
        '严格遵守以下反幻觉规则：\n'
        '1. 仅提取原文或截图中明确存在的待办事项；不要编造未出现的事项。\n'
        '2. 仅当原文或截图明确给出了日期、具体时刻且表达了截止含义（如“前/截止/最晚/不晚于”）时，'
        '才输出带时区偏移的 ISO 8601 deadline；如果时间缺失、含糊（如“周五之前”没说几点、“明天还书”没说几点、“前后/有空”），'
        'deadline 必须为 null，并在 uncertainties 说明原因。\n'
        '3. 如果原文未说明地点或耗时，location / duration_minutes 必须为 null，严禁擅自猜测。\n'
        '4. 将取件码、房间号、需要携带的材料等细节写入 notes，并可给出最多 5 个简短中文 tags。\n'
        '5. evidence 必须是原文中的原话片段（纯文本场景尽量逐字引用）或截图中的关键原文摘录。\n'
        '6. 只输出一个合法 JSON 对象，格式为：\n'
        '{"candidates": [{"title": "...", "deadline": "YYYY-MM-DDTHH:MM:SS+08:00 或 null", '
        '"location": "地点或 null", "duration_minutes": 整数或null, "priority": "low|normal|high", '
        '"notes": "...", "tags": ["..."], "evidence": "...", "original_time_expression": "...", '
        '"confidence": 0.0到1.0, "uncertainties": ["..."]}]}'
    )
    user_parts = [
        f'当前来源基准时间：{local_anchor.isoformat()}（{weekday}，时区 {timezone}）。',
    ]
    if has_image:
        user_parts.append('请结合用户上传的截图内容（识别文字、时间、地点、取件码/通知细节）与补充说明，提取候选任务。')
    if text and text != '[截图待识别]':
        user_parts.append(f'来源原文：\n{text}')
    return system_prompt, '\n'.join(user_parts)


_LLM_HTTP_CLIENT: httpx.Client | None = None


def _shared_llm_http() -> httpx.Client:
    global _LLM_HTTP_CLIENT
    if _LLM_HTTP_CLIENT is None or _LLM_HTTP_CLIENT.is_closed:
        _LLM_HTTP_CLIENT = httpx.Client(timeout=30.0)
    return _LLM_HTTP_CLIENT


def call_openai_compatible_chat(
    *,
    base_url: str,
    api_key: str,
    model: str,
    system_prompt: str,
    user_prompt: str,
    image_data: str | None = None,
    image_mime: str | None = None,
    timeout: float = 25.0,
) -> str:
    """调用兼容 `OpenAI` 协议的 `/chat/completions` 接口，支持纯文本或附带 `Base64` 图像的多模态消息。"""
    clean_base = base_url.rstrip('/')
    endpoint = clean_base if clean_base.endswith('/chat/completions') else f'{clean_base}/chat/completions'
    if image_data and image_mime:
        user_content: Any = [
            {'type': 'text', 'text': user_prompt},
            {'type': 'image_url', 'image_url': {'url': f'data:{image_mime};base64,{image_data}'}},
        ]
    else:
        user_content = user_prompt

    payload = {
        'model': model,
        'temperature': 0.1,
        'messages': [
            {'role': 'system', 'content': system_prompt},
            {'role': 'user', 'content': user_content},
        ],
    }
    headers = {
        'Authorization': f'Bearer {api_key}',
        'Content-Type': 'application/json',
    }
    response = _shared_llm_http().post(endpoint, headers=headers, json=payload, timeout=timeout)
    response.raise_for_status()
    body = response.json()
    choices = body.get('choices') or []
    if not choices:
        raise ValueError('Empty choices in LLM response')
    content = choices[0].get('message', {}).get('content', '')
    if isinstance(content, list):
        content = ''.join(part.get('text', '') for part in content if isinstance(part, dict))
    if not isinstance(content, str) or not content.strip():
        raise ValueError('Empty content in LLM response')
    return content


def extract_with_llm(
    text: str,
    anchor: datetime,
    timezone: str,
    image_data: str | None = None,
    image_mime: str | None = None,
) -> list[dict[str, Any]]:
    """按图像与视觉模型配置调用对应大模型接口抽取候选任务，并执行证据锚点校验。"""
    use_vision = bool(image_data and image_mime and is_vision_configured())
    model = current_vision_model() if use_vision else current_llm_model()
    assert model is not None
    timeout_raw = _env('LLM_TIMEOUT_SECONDS')
    try:
        timeout = max(3.0, min(90.0, float(timeout_raw))) if timeout_raw else 25.0
    except ValueError:
        timeout = 25.0

    system_prompt, user_prompt = _build_prompts(text, anchor, timezone, use_vision)
    base_url = (_env('LLM_VISION_BASE_URL') or _env('LLM_BASE_URL')) if use_vision else _env('LLM_BASE_URL')
    api_key = (_env('LLM_VISION_API_KEY') or _env('LLM_API_KEY')) if use_vision else _env('LLM_API_KEY')
    raw_content = call_openai_compatible_chat(
        base_url=base_url,
        api_key=api_key,
        model=model,
        system_prompt=system_prompt,
        user_prompt=user_prompt,
        image_data=image_data if use_vision else None,
        image_mime=image_mime if use_vision else None,
        timeout=timeout,
    )
    parsed = _parse_json_payload(raw_content)
    raw_candidates = parsed.get('candidates', []) if isinstance(parsed, dict) else parsed if isinstance(parsed, list) else []
    return ground_and_validate_candidates(raw_candidates, text, has_image=use_vision)


def _image_fallback_candidate(text: str, reason: str) -> list[dict[str, Any]]:
    """截图未能提取出有效文字时生成待核对占位候选，避免用户上传的截图无响应丢失。"""
    caption = '' if text.strip() in ('', '[截图待识别]') else text.strip()
    title = caption[:200] if caption else '截图待核对事项'
    return [
        dict(
            title=title,
            deadline=None,
            location=None,
            duration_minutes=None,
            priority='normal',
            notes='',
            tags=['截图'],
            evidence=caption or '[已上传截图，待核对内容]',
            original_time_expression=caption or '[截图]',
            confidence=None,
            evidence_grounded=True,
            uncertainties=[reason, '截止时间待确认', '地点待确认', '预计耗时待确认'],
        )
    ]


def extract_source_with_ocr(
    text: str,
    anchor: datetime,
    timezone: str,
    image_data: str | None = None,
    image_mime: str | None = None,
) -> tuple[list[dict[str, Any]], str, str | None, str | None]:
    """多级联合抽取：优先走视觉大模型，其次走 `OCR` 识别后交文本大模型，异常或未配置时回退离线规则。"""
    has_image = bool(image_data and image_mime)
    caption = '' if text.strip() in ('', '[截图待识别]') else text.strip()
    ocr_text: str | None = None
    ocr_engine: str | None = None

    if has_image and is_llm_configured() and is_vision_configured():
        try:
            candidates = extract_with_llm(text, anchor, timezone, image_data=image_data, image_mime=image_mime)
            if candidates or not caption:
                return candidates, 'llm-multimodal-v1', None, None
        except Exception:
            pass  # 视觉模型调用失败时继续走 `OCR` 与离线规则回退通道

    if has_image:
        ocr_text, ocr_engine = ocr.extract_text_from_image(image_data or '', image_mime or 'image/png')
        combined_text = '\n'.join(part for part in (caption, ocr_text) if part).strip()

        if combined_text:
            if is_llm_configured():
                try:
                    candidates = extract_with_llm(combined_text, anchor, timezone, image_data=None, image_mime=None)
                    if not ocr_text and not is_vision_configured():
                        for item in candidates:
                            note = '当前主模型仅支持文本，已按附带文字抽取（截图未识别到文字，可配置 LLM_VISION_MODEL）'
                            if note not in item['uncertainties']:
                                item['uncertainties'].append(note)
                    engine_label = 'llm-ocr-v1' if ocr_text else 'llm-multimodal-v1'
                    if candidates:
                        return candidates, engine_label, ocr_text, ocr_engine
                except Exception:
                    fallback = parser.extract(combined_text, anchor, timezone)
                    for item in fallback:
                        if '大模型暂不可用，已自动回退规则解析' not in item['uncertainties']:
                            item['uncertainties'].append('大模型暂不可用，已自动回退规则解析')
                    return fallback, ('rules-ocr-v1' if ocr_text else 'rules-v1'), ocr_text, ocr_engine

            candidates = parser.extract(combined_text, anchor, timezone)
            if candidates:
                return candidates, ('rules-ocr-v1' if ocr_text else 'rules-v1'), ocr_text, ocr_engine

        # 截图与附带说明均未提取出可读文字时，返回带原因说明的占位候选项
        if is_llm_configured() and not is_vision_configured():
            reason = (
                '截图未识别到清晰文字，且当前主模型仅支持文本；请对照截图手动补充，或在 .env 配置 LLM_VISION_MODEL'
                if ocr_engine else
                '当前主模型仅支持文本且本机未检测到 OCR 引擎；请对照截图手动补充，或在 .env 配置 LLM_VISION_MODEL'
            )
        else:
            reason = (
                '截图未识别到清晰文字，请对照截图手动补充'
                if ocr_engine else
                '未检测到本地 OCR 引擎或视觉大模型，请对照截图手动补充'
            )
        return _image_fallback_candidate(text, reason), 'rules-v1', ocr_text, ocr_engine

    # 纯文本来源优先调用文本大模型，失败时切换离线规则解析并写入不确定项说明
    if is_llm_configured():
        try:
            candidates = extract_with_llm(text, anchor, timezone)
            if candidates:
                return candidates, 'llm-multimodal-v1', None, None
        except Exception:
            fallback = parser.extract(text, anchor, timezone)
            for item in fallback:
                if '大模型暂不可用，已自动回退规则解析' not in item['uncertainties']:
                    item['uncertainties'].append('大模型暂不可用，已自动回退规则解析')
            return fallback, 'rules-v1', None, None

    return parser.extract(text, anchor, timezone), 'rules-v1', None, None


def extract_source_candidates(
    text: str,
    anchor: datetime,
    timezone: str,
    image_data: str | None = None,
    image_mime: str | None = None,
) -> tuple[list[dict[str, Any]], str]:
    """兼容旧调用签名的封装函数，返回候选任务列表与实际使用的抽取器标识。"""
    candidates, extractor_used, _, _ = extract_source_with_ocr(
        text, anchor, timezone, image_data=image_data, image_mime=image_mime,
    )
    return candidates, extractor_used
