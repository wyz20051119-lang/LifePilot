"""候选任务核对规则：结合语义场景聚类匹配疑似关联任务，并按信息价值排序待核对问题。"""
import hashlib
import json
import re

CONCEPT_CLUSTERS = (
    ('快递寄取', ('快递', '包裹', '取件', '驿站', '快递柜', '菜鸟', '丰巢', '取件码')),
    ('缴费续费', ('电费', '水费', '水电', '网费', '校园网', '话费', '充值', '缴费', '续费', '账单', '会员')),
    ('物品借还', ('图书', '还书', '借书', '图书馆', '借阅', '归还', '充电宝', '器材')),
    ('预约办理', ('预约', '挂号', '体检', '办证', '盖章', '证明', '报销', '政务', '银行')),
    ('课程作业与实验', ('实验', '报告', '作业', '论文', '实验室', '课程')),
    ('会议讨论', ('开会', '例会', '组会', '会议', '讨论', '答辩')),
    ('医疗健康', ('校医院', '复查', '看病', '取药')),
    ('材料打印', ('打印', '复印', '材料')),
)


def revision(data):
    """将任务数据按键排序序列化后计算 `SHA-256` 摘要，用于并发更新时的乐观锁版本比对。"""
    return hashlib.sha256(json.dumps(data, sort_keys=True, ensure_ascii=False).encode()).hexdigest()


def _concepts(text: str) -> set[str]:
    """识别文本命中的生活事务场景分类（如快递寄取、图书借还）。"""
    found = set()
    for name, keywords in CONCEPT_CLUSTERS:
        if any(keyword in text for keyword in keywords):
            found.add(name)
    return found


def review_candidate(candidate, tasks):
    """比对候选任务与既有任务的词语重合度及场景关联，生成最多 3 条疑似关联任务与核对问题。"""
    def words(text):
        text = re.sub(r'\d+|今天|明天|后天|上午|下午|晚上|之前|时间|改为|改到|更新', '', text or '')
        return set(re.findall(r'[a-z]{3,}', text.lower())) | {
            text[i:i + 2] for i in range(len(text) - 1) if all('\u4e00' <= ch <= '\u9fff' for ch in text[i:i + 2])
        }

    cand_title = candidate['title']
    cand_scope = f"{cand_title} {candidate.get('location') or ''} {candidate.get('evidence') or ''} {candidate.get('notes') or ''}"
    tokens = words(cand_title)
    cand_concepts = _concepts(cand_scope)
    cand_loc = (candidate.get('location') or '').strip()

    matches = []
    for task in tasks:
        task_title = task['title']
        task_scope = f"{task_title} {task.get('location') or ''} {task.get('notes') or ''}"
        other = words(task_title)
        overlap = tokens & other
        exact = cand_title == task_title
        shared_concepts = cand_concepts & _concepts(task_scope)
        same_loc = bool(cand_loc and task.get('location') and (cand_loc in task['location'] or task['location'] in cand_loc))

        if exact:
            score = 2.0
            reason = '任务名称一致，仍需核对是否同一事项'
        elif overlap and len(overlap) / max(1, min(len(tokens), len(other))) >= 0.5:
            score = 1.0 + len(overlap) / max(1, len(tokens | other))
            reason = '名称中有相同事项词语，仍需核对'
        elif shared_concepts and (same_loc or overlap or task.get('status') != 'done'):
            score = 0.7 + (0.2 if same_loc else 0.0)
            reason = f"属于同一生活场景（{'、'.join(sorted(shared_concepts))}），请核对是否为已有任务变更"
        else:
            continue
        matches.append((score, dict(id=task['id'], title=task_title, reason=reason)))

    matches = [item for _, item in sorted(matches, key=lambda pair: (-pair[0], pair[1]['id']))[:3]]

    # 按信息价值（`VoI`）排序核对问题：先确认是否为既有任务变更以防重复建单，再补齐排程必需的耗时，最后核实含糊截止时间
    questions = []
    if matches:
        questions.append(dict(
            field='resolution',
            title='这是新事项，还是已有任务的变更？',
            reason='先核对关联，避免把变更消息重复建成任务。',
        ))
    if candidate['duration_minutes'] is None:
        questions.append(dict(
            field='duration_minutes',
            title='这件事预计需要多少分钟？',
            reason='缺少耗时无法判断空档能否容纳；也可先保存，稍后补充。',
        ))
    if candidate['deadline'] is None and re.search(
        r'周[一二三四五六日天]|今天|明天|后天|下午|上午|晚上|截止|最晚|之前|\d{1,2}点|改期',
        candidate['evidence'],
    ):
        questions.append(dict(
            field='deadline',
            title='原文时间是否代表明确的截止时间？',
            reason='解析无法确定精确截止。若只是希望执行的时段，可暂不填截止，生成方案后核对执行时段。',
        ))
    return dict(questions=questions, related_tasks=matches)
