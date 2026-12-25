"""验证四类生活琐事服务连接、生活节奏评估、7 天节奏回顾与 `AI` 隐私介入边界控制。"""


def _create_and_extract(client, text: str):
    src = client.post('/sources', json={'text': text, 'timezone': 'Asia/Shanghai'})
    assert src.status_code == 201, src.text
    res = client.post(f"/sources/{src.json()['id']}/extract")
    assert res.status_code == 200, res.text
    return src.json()['id'], res.json()['candidates']


def test_four_life_scenarios_and_service_actions(client):
    # 1. 快递领取 + 同片区顺路跑腿
    sid, cands = _create_and_extract(
        client,
        '今天晚上八点前去北门菜鸟驿站拿快递，取件码 5-2-3018，预计15分钟；今天晚上九点前去打印店打印资料，预计10分钟。',
    )
    assert len(cands) == 2
    assert cands[0]['title'] == '领取快递'
    assert cands[0]['service_action']['kind'] == 'parcel'
    assert cands[0]['service_action']['pickup_code'] == '5-2-3018'

    for idx, c in enumerate(cands):
        payload = {k: c[k] for k in ('title', 'deadline', 'location', 'duration_minutes', 'priority', 'notes', 'tags')}
        r = client.post(f'/sources/{sid}/candidates/{idx}/confirm', json=payload)
        assert r.status_code == 201, r.text

    # 2. 缴费续费
    _, bill_cands = _create_and_extract(client, '明天中午十二点前缴纳宿舍电费 50元，预计10分钟。')
    assert bill_cands[0]['service_action']['kind'] == 'bill'
    assert bill_cands[0]['service_action']['amount'] == '¥50'

    # 3. 预约办理 + 导出 `.ics` 系统日历
    sid_appt, appt_cands = _create_and_extract(
        client,
        '后天上午十点前去校医院体检预约签到，请携带身份证、校园卡并保持空腹，预计45分钟。',
    )
    assert appt_cands[0]['service_action']['kind'] == 'appointment'
    assert '身份证' in appt_cands[0]['service_action']['materials']
    p_appt = {k: appt_cands[0][k] for k in ('title', 'deadline', 'location', 'duration_minutes', 'priority', 'notes', 'tags')}
    task_appt = client.post(f'/sources/{sid_appt}/candidates/0/confirm', json=p_appt).json()

    ics_res = client.get(f"/tasks/{task_appt['id']}/calendar.ics")
    assert ics_res.status_code == 200
    assert 'BEGIN:VCALENDAR' in ics_res.text


def test_rhythm_pulse_explainability_and_guardrails_pause(client):
    # 创建同片区两项待办以触发顺路集中办提醒
    for title, loc in (('领取快递', '北门菜鸟驿站'), ('打印实验报告', '北门打印店')):
        r = client.post('/tasks', json={
            'title': title,
            'location': loc,
            'duration_minutes': 15,
            'priority': 'normal',
            'notes': '取件码：8-1-2046' if '快递' in title else '',
            'tags': ['跑腿'],
            'timezone': 'Asia/Shanghai',
        })
        assert r.status_code == 201

    # 关闭夜间免打扰窗口对当前测试时钟的干扰，验证顺路提醒、低电量提示与可解释字段
    patch_res = client.patch('/copilot/guardrails', json={
        'quiet_hours_start': '03:00',
        'quiet_hours_end': '03:05',
        'reminder_frequency': 'balanced',
        'local_only_privacy': True,
    })
    assert patch_res.status_code == 200
    assert patch_res.json()['preferences']['local_only_privacy'] is True

    health = client.get('/health').json()
    assert health['local_only_privacy'] is True
    assert health['llm_configured'] is False

    pulse = client.post('/copilot/rhythm-pulse', json={
        'tz_name': 'Asia/Shanghai',
        'battery_level': 0.15,
        'battery_charging': False,
        'continuous_screen_minutes': 25,
    })
    assert pulse.status_code == 200, pulse.text
    body = pulse.json()
    assert body['rhythm_advice'] is not None
    assert 'explain' in body['rhythm_advice']
    assert body['rhythm_advice']['explain']['why']
    assert body['opportunistic_reminder'] is not None
    assert body['opportunistic_reminder']['kind'] == 'errand_batch'
    assert body['period_review']['window_days'] == 7
    assert len(body['period_review']['daily_bars']) == 7

    # 验证可暂停：暂停 2 小时后不再返回主动顺路提醒与状态介入建议
    pause_res = client.post('/copilot/guardrails/pause', json={'minutes': 120, 'tz_name': 'Asia/Shanghai'})
    assert pause_res.status_code == 200
    assert pause_res.json()['is_paused'] is True

    paused_pulse = client.get('/copilot/rhythm-pulse').json()
    assert paused_pulse['guardrails']['is_paused'] is True
    assert paused_pulse['opportunistic_reminder'] is None
    assert paused_pulse['rhythm_advice'] is None

    # 立即恢复
    resume_res = client.post('/copilot/guardrails/pause', json={'resume': True, 'tz_name': 'Asia/Shanghai'})
    assert resume_res.status_code == 200
    assert resume_res.json()['is_paused'] is False
