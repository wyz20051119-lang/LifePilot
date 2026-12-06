"""Deterministic, evidence-preserving offline parser used as zero-cost baseline and LLM fallback."""
import re
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo

KNOWN_LOCATIONS = (
    '北门菜鸟驿站', '南门菜鸟驿站', '东门菜鸟驿站', '西门菜鸟驿站',
    '菜鸟驿站', '快递驿站', '快递柜',
    '图书馆', '自习室', '教务处', '行政楼', '财务处', '学生处',
    '校医院', '体育馆', '打印店', '实验室', '教学楼', '食堂',
)


def number(value: str) -> int:
    if value.isdecimal():
        return int(value)
    digits = '零一二三四五六七八九'
    if value == '两':
        return 2
    if '十' in value:
        left, right = value.split('十')
        return (digits.index(left) if left else 1) * 10 + (digits.index(right) if right else 0)
    return digits.index(value)


def deadline(text: str, anchor: datetime, timezone: str) -> str | None:
    if not re.search(r'前|截止|最晚|不晚于', text) or '前后' in text or '大后天' in text or re.search(r'点(?:半|[零一二三四五六七八九十\d]+分?)?(?:之?后|以后)', text):
        return None
    local = anchor.astimezone(ZoneInfo(timezone))
    dates = re.findall(r'\d{4}-\d{2}-\d{2}|今天|明天|后天', text)
    times = re.findall(r'(上午|下午|晚上|中午)?([零一二三四五六七八九十两\d]{1,3})(?:点(?:(半)|([零一二三四五六七八九十\d]{1,3})分)?|[:：](\d{2}))(?=之前|前|截止|\s|$)', text)
    # Keep strict unambiguous-date + clock-time contract in offline rules mode.
    if len(dates) != 1 or len(times) != 1:
        return None
    try:
        date = (local + timedelta(days={'今天': 0, '明天': 1, '后天': 2}[dates[0]])).date() if dates[0] in ('今天', '明天', '后天') else datetime.strptime(dates[0], '%Y-%m-%d').date()
        period, hour_text, half, minute_cn, minute_clock = times[0]
        minute_text = '半' if half else minute_cn or minute_clock
        hour = number(hour_text)
        minute = 30 if minute_text == '半' else number(minute_text.removesuffix('分')) if minute_text else 0
        if period:
            if not 1 <= hour <= 12:
                return None
            if period in ('上午', '晚上') and hour == 12:
                return None
            if period in ('下午', '晚上', '中午') and hour < 12:
                hour += 12
        elif hour <= 12 and ':' not in text and '：' not in text:
            return None
        return datetime(date.year, date.month, date.day, hour, minute, tzinfo=ZoneInfo(timezone)).isoformat()
    except (ValueError, KeyError):
        return None


def parse_duration(evidence: str) -> int | None:
    hour_min = re.search(r'(\d+(?:\.\d+)?)\s*个?小时(?:\s*(\d{1,2})\s*分钟?)?', evidence)
    if hour_min:
        total = round(float(hour_min[1]) * 60) + (int(hour_min[2]) if hour_min[2] else 0)
        return total if 1 <= total <= 1440 else None
    cn_hour = re.search(r'([一二三四五六七八九十两])个?小时(半)?', evidence)
    if cn_hour:
        total = number(cn_hour[1]) * 60 + (30 if cn_hour[2] else 0)
        return total if 1 <= total <= 1440 else None
    if re.search(r'半个?小时', evidence):
        return 30
    minutes = re.search(r'(\d{1,4})分钟', evidence)
    if minutes:
        val = int(minutes[1])
        return val if 1 <= val <= 1440 else None
    return None


def parse_location(evidence: str) -> str | None:
    for place in KNOWN_LOCATIONS:
        if place in evidence:
            return place
    return None


MODIFIER_CLAUSE_RE = re.compile(
    r'^(?:预计|大概|大约|约|耗时|需时|取件码|提取码|密码|房间号|地点[：:]|位置[：:]|备注[：:]|(?:\d+(?:\.\d+)?|[一二三四五六七八九十两半])(?:个?小时|分钟))'
)


def _split_task_fragments(text: str) -> list[str]:
    merged: list[str] = []
    for sentence in re.split(r'[。；;\n]+', text):
        sentence = sentence.strip()
        if not sentence:
            continue
        sentence_parts: list[str] = []
        for clause in re.split(r'[，,]+', sentence):
            part = clause.strip()
            if not part:
                continue
            if sentence_parts and MODIFIER_CLAUSE_RE.match(part):
                sentence_parts[-1] = f'{sentence_parts[-1]}，{part}'
            else:
                sentence_parts.append(part)
        merged.extend(sentence_parts)
    return merged


def extract(text: str, anchor: datetime, timezone: str) -> list[dict]:
    candidates = []
    for evidence in _split_task_fragments(text):
        title = (
            '归还图书' if '还书' in evidence
            else '领取快递' if re.search(r'取快递|领快递|取包裹|拿快递', evidence)
            else evidence[:200]
        )
        location = parse_location(evidence)
        minutes = parse_duration(evidence)
        due = deadline(evidence, anchor, timezone)
        priority = 'high' if re.search(r'紧急|加急|务必|立刻', evidence) else 'normal'

        notes_parts = []
        tags = []
        pickup = re.search(r'取件码[：:\s]*([A-Za-z0-9\-]{3,20})', evidence)
        if pickup:
            notes_parts.append(f'取件码：{pickup[1]}')
            tags.append('快递')

        unknown = [label for label, value in [('截止时间待确认', due), ('地点待确认', location), ('预计耗时待确认', minutes)] if value is None]
        candidates.append(dict(
            title=title,
            deadline=due,
            location=location,
            duration_minutes=minutes,
            priority=priority,
            notes='\n'.join(notes_parts),
            tags=tags,
            evidence=evidence,
            original_time_expression=evidence,
            confidence=None,
            evidence_grounded=True,
            uncertainties=unknown,
        ))
    return candidates
