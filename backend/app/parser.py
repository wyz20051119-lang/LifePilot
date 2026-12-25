"""保留原文证据锚点的离线规则解析器，在未配置大模型或远程调用异常时提供确定性提取。"""
import re
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo

KNOWN_LOCATIONS = (
    '北门菜鸟驿站', '南门菜鸟驿站', '东门菜鸟驿站', '西门菜鸟驿站',
    '菜鸟驿站', '快递驿站', '丰巢快递柜', '快递柜',
    '图书馆', '自习室', '教务处', '行政楼', '财务处', '学生处', '宿管中心',
    '校医院', '体检中心', '体育馆', '打印店', '实验室', '教学楼', '食堂', '营业厅', '银行',
)


def number(value: str) -> int:
    """将阿拉伯数字或百以内的中文数字转换为整数。"""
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
    """仅当原文包含明确截止词、唯一日期与具体时刻时，推算带时区的 `ISO 8601` 截止时间。"""
    if not re.search(r'前|截止|最晚|不晚于', text) or '前后' in text or '大后天' in text or re.search(r'点(?:半|[零一二三四五六七八九十\d]+分?)?(?:之?后|以后)', text):
        return None
    local = anchor.astimezone(ZoneInfo(timezone))
    dates = re.findall(r'\d{4}-\d{2}-\d{2}|今天|明天|后天', text)
    times = re.findall(r'(上午|下午|晚上|中午)?([零一二三四五六七八九十两\d]{1,3})(?:点(?:(半)|([零一二三四五六七八九十\d]{1,3})分)?|[:：](\d{2}))(?=之前|前|截止|\s|$)', text)
    # 离线规则要求日期与时刻均唯一命中；出现多处时间或缺失具体时刻时返回空值待人工确认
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
    """从原文片段提取预计耗时（分钟），合法范围限制在 1 至 1440 分钟之间。"""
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
    """按预置校园与生活常见地点词表匹配地点名称。"""
    for place in KNOWN_LOCATIONS:
        if place in evidence:
            return place
    return None


MODIFIER_CLAUSE_RE = re.compile(
    r'^(?:预计|大概|大约|约|耗时|需时|取件码|提取码|取货码|密码|房间号|地点[：:]|位置[：:]|备注[：:]|请携带|携带|需带|金额|待缴|欠费|(?:\d+(?:\.\d+)?|[一二三四五六七八九十两半])(?:个?小时|分钟))'
)


def _split_task_fragments(text: str) -> list[str]:
    """按句末标点切分多条事项；逗号后的耗时、取件码或地点补充子句并入前一条，防止拆出残缺事项。"""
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


def _infer_offline_title_and_meta(evidence: str) -> tuple[str, list[str], list[str]]:
    """离线识别快递领取、缴费续费、物品归还与预约办理四类高频生活琐事，提炼简洁标题与结构化备注。"""
    notes_parts: list[str] = []
    tags: list[str] = []

    pickup = re.search(
        r'(?:取件码|提取码|取货码|凭码)[：:\s]*([A-Za-z0-9][A-Za-z0-9\-]{2,19})'
        r'|(?<![A-Za-z0-9])(\d{1,3}-\d{1,3}-\d{3,6})(?![A-Za-z0-9])',
        evidence,
    )
    if pickup:
        code = pickup[1] or pickup[2]
        notes_parts.append(f'取件码：{code}')
        tags.append('快递')

    amount_m = re.search(r'(?:¥|￥|人民币)\s*(\d+(?:\.\d{1,2})?)|(\d+(?:\.\d{1,2})?)\s*元', evidence)
    if amount_m:
        amt = amount_m[1] or amount_m[2]
        notes_parts.append(f'涉及金额：{amt} 元')

    materials = [kw for kw in ('身份证', '学生证', '校园卡', '成绩单', '报名表', '照片', '空腹') if kw in evidence]
    if materials:
        notes_parts.append(f'携带/准备：{"、".join(materials)}')

    if '还书' in evidence:
        title = '归还图书'
        if '借还' not in tags:
            tags.append('归还')
    elif re.search(r'归还|退还', evidence) and '充电宝' in evidence:
        title = '归还共享充电宝'
        tags.append('归还')
    elif re.search(r'取快递|领快递|取包裹|拿快递|驿站.*取|包裹已到|快件已到', evidence) or pickup:
        title = '领取快递'
        if '快递' not in tags:
            tags.append('快递')
    elif re.search(r'水电费|电费|水费|网费|校园网|宽带|话费|校园卡充值|会员续费|缴费|续费', evidence):
        tags.append('缴费')
        if '电费' in evidence:
            title = '缴纳宿舍电费' if '宿舍' in evidence or '寝室' in evidence else '缴纳电费'
        elif '水费' in evidence or '水电' in evidence:
            title = '缴纳水电费'
        elif '校园网' in evidence or '网费' in evidence or '宽带' in evidence:
            title = '办理校园网续费'
        elif '话费' in evidence:
            title = '充值手机话费'
        elif '会员' in evidence:
            title = '处理会员续费'
        else:
            title = evidence[:200]
    elif re.search(r'预约|挂号|体检|办证|盖章', evidence):
        tags.append('预约')
        title = evidence[:200]
    else:
        title = evidence[:200]

    return title, notes_parts, list(dict.fromkeys(tags))


def extract(text: str, anchor: datetime, timezone: str) -> list[dict]:
    """从自由文本提取候选任务列表，保留原话证据并标注缺失的截止时间、地点与预计耗时。"""
    candidates = []
    for evidence in _split_task_fragments(text):
        title, notes_parts, tags = _infer_offline_title_and_meta(evidence)
        location = parse_location(evidence)
        minutes = parse_duration(evidence)
        due = deadline(evidence, anchor, timezone)
        priority = 'high' if re.search(r'紧急|加急|务必|立刻|欠费|停电|停机|逾期', evidence) else 'normal'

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
