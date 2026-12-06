import base64
import json
from datetime import datetime

import app.llm_extractor as llm_extractor
import app.ocr as ocr_mod

# Minimal valid 1x1 PNG bytes for multimodal upload tests
TINY_PNG_B64 = base64.b64encode(
    b'\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR\x00\x00\x00\x01\x00\x00\x00\x01\x08\x06\x00\x00\x00\x1f\x15\xc4\x89'
    b'\x00\x00\x00\nIDATx\x9cc`\x00\x00\x00\x02\x00\x01H\xaf\xa4q\x00\x00\x00\x00IEND\xaeB`\x82'
).decode('ascii')


def _create_task(client, title, duration, deadline=None, location=None, priority='normal'):
    res = client.post('/tasks', json={
        'title': title,
        'duration_minutes': duration,
        'deadline': deadline,
        'location': location,
        'priority': priority,
    })
    assert res.status_code == 201, res.text
    return res.json()


def test_multimodal_image_source_storage_and_validation(client):
    # Invalid mime / missing pair / bad base64 rejected
    assert client.post('/sources', json={'text': 'hi', 'image_data': TINY_PNG_B64}).status_code == 422
    assert client.post('/sources', json={'text': 'hi', 'image_mime': 'image/png'}).status_code == 422
    assert client.post('/sources', json={'text': 'hi', 'image_data': 'not-base64!!!', 'image_mime': 'image/png'}).status_code == 422
    assert client.post('/sources', json={'text': '', 'image_data': TINY_PNG_B64, 'image_mime': 'image/gif'}).status_code == 422

    # Image-only source succeeds and defaults text cleanly
    created = client.post('/sources', json={'image_data': TINY_PNG_B64, 'image_mime': 'image/png'})
    assert created.status_code == 201, created.text
    data = created.json()
    assert data['has_image'] is True
    assert data['text'] == '[截图待识别]'
    assert 'image_data' not in data

    # List endpoint stays lightweight (omits image_data blob)
    listed = client.get('/sources').json()
    assert listed[0]['has_image'] is True
    assert 'image_data' not in listed[0]

    # Single source read & extract return image_data for preview
    detail = client.get(f"/sources/{data['id']}").json()
    assert detail['image_data'] == TINY_PNG_B64
    extracted = client.post(f"/sources/{data['id']}/extract").json()
    assert extracted['image_data'] == TINY_PNG_B64
    assert len(extracted['candidates']) == 1
    assert extracted['extractor'] == 'rules-v1'


def test_llm_multimodal_extraction_grounding_and_hallucination_guard(client, monkeypatch):
    monkeypatch.setenv('LLM_API_KEY', 'fake-test-key')
    monkeypatch.setenv('LLM_BASE_URL', 'https://example.invalid/v1')
    monkeypatch.setenv('LLM_MODEL', 'test-text-model')
    monkeypatch.setenv('LLM_VISION_MODEL', 'test-vision-model')

    health = client.get('/health').json()
    assert health['llm_configured'] is True
    assert health['extractor'] == 'llm-multimodal-v1'

    captured_calls = []

    def fake_chat(**kwargs):
        captured_calls.append(kwargs)
        return json.dumps({
            'candidates': [
                {
                    'title': '去北门菜鸟驿站取快递',
                    'deadline': '2040-11-09T17:15:00+08:00',
                    'location': '北门菜鸟驿站',
                    'duration_minutes': 20,
                    'priority': 'high',
                    'notes': '取件码：12-3-456',
                    'tags': ['快递', '顺路'],
                    'evidence': '明天下午五点一刻前去北门菜鸟驿站拿快递，取件码 12-3-456',
                    'original_time_expression': '明天下午五点一刻前',
                    'confidence': 0.94,
                    'uncertainties': [],
                },
                {
                    'title': '虚构的任务测试',
                    'deadline': 'invalid-date-format',
                    'location': None,
                    'duration_minutes': 99999,
                    'priority': 'normal',
                    'notes': '',
                    'tags': [],
                    'evidence': '这段话根本不存在于原文里',
                    'original_time_expression': '胡编的时间',
                    'confidence': 0.99,
                    'uncertainties': [],
                },
            ]
        }, ensure_ascii=False)

    monkeypatch.setattr(llm_extractor, 'call_openai_compatible_chat', fake_chat)

    src = client.post('/sources', json={
        'text': '明天下午五点一刻前去北门菜鸟驿站拿快递，取件码 12-3-456',
        'timezone': 'Asia/Shanghai',
    }).json()
    result = client.post(f"/sources/{src['id']}/extract").json()
    assert result['extractor'] == 'llm-multimodal-v1'
    assert captured_calls[0]['model'] == 'test-text-model'

    first, second = result['candidates']
    assert first['title'] == '去北门菜鸟驿站取快递'
    assert first['evidence_grounded'] is True
    assert first['confidence'] == 0.94
    assert first['notes'] == '取件码：12-3-456'
    assert first['tags'] == ['快递', '顺路']
    assert datetime.fromisoformat(first['deadline']) == datetime.fromisoformat('2040-11-09T17:15:00+08:00')

    # Hallucinated candidate has invalid deadline stripped, bogus duration stripped,
    # ungrounded evidence flagged, and confidence capped <= 0.5
    assert second['deadline'] is None
    assert second['duration_minutes'] is None
    assert second['evidence_grounded'] is False
    assert second['confidence'] <= 0.5
    assert any('证据锚点' in u for u in second['uncertainties'])


def test_llm_failure_gracefully_falls_back_to_rules(client, monkeypatch):
    monkeypatch.setenv('LLM_API_KEY', 'fake-test-key')
    monkeypatch.setenv('LLM_BASE_URL', 'https://example.invalid/v1')
    monkeypatch.setenv('LLM_MODEL', 'test-text-model')

    def boom(**kwargs):
        raise RuntimeError('upstream timeout')

    monkeypatch.setattr(llm_extractor, 'call_openai_compatible_chat', boom)

    src = client.post('/sources', json={
        'text': '紧急：明天下午五点前去北门菜鸟驿站取快递，预计半小时，取件码 88-6-201',
        'timezone': 'Asia/Shanghai',
    }).json()
    result = client.post(f"/sources/{src['id']}/extract").json()
    assert result['extractor'] == 'rules-v1'
    cand = result['candidates'][0]
    assert cand['location'] == '北门菜鸟驿站'
    assert cand['duration_minutes'] == 30
    assert cand['priority'] == 'high'
    assert '取件码：88-6-201' in cand['notes']
    assert '快递' in cand['tags']
    assert any('回退规则解析' in u for u in cand['uncertainties'])


def test_semantic_review_matches_synonym_tasks(client):
    existing = _create_task(client, '去菜鸟驿站拿包裹', 20, location='菜鸟驿站')
    src = client.post('/sources', json={'text': '快递改到周五下午取'}).json()
    extracted = client.post(f"/sources/{src['id']}/extract").json()
    related = extracted['candidates'][0]['review']['related_tasks']
    assert any(item['id'] == existing['id'] for item in related)


def test_smart_schedule_respects_rest_hours_and_venue_hours(client):
    # Window starts at 00:00 midnight; rest hours (23:00-08:00) + 教务处 (08:30-17:30) apply
    admin_task = _create_task(client, '交材料盖章', 30, deadline='2041-11-08T20:00:00+08:00', location='教务处')
    lib_task = _create_task(client, '还书', 30, deadline='2041-11-08T20:00:00+08:00', location='图书馆')

    plan = client.post('/plans/generate', json={
        'start_at': '2041-11-08T00:00:00+08:00',
        'end_at': '2041-11-08T23:59:00+08:00',
        'buffer_minutes': 10,
        'respect_rest_hours': True,
    }).json()
    assert plan['algorithm'] == 'smart-spatiotemporal-v2'
    items = {item['task_id']: item for item in plan['items']}
    # Library opens at 08:00 (not midnight!)
    assert datetime.fromisoformat(items[lib_task['id']]['start_at']) >= datetime.fromisoformat('2041-11-08T08:00:00+08:00')
    # Admin office opens at 08:30
    assert datetime.fromisoformat(items[admin_task['id']]['start_at']) >= datetime.fromisoformat('2041-11-08T08:30:00+08:00')
    assert items[admin_task['id']]['venue_hours'] == '08:30–17:30'
    assert any('夜间作息' in w for w in plan['warnings'])

    # Evening-only window 18:00-21:00: 教务处 is closed after 17:30 so it must be explained as unscheduled
    evening = client.post('/plans/generate', json={
        'start_at': '2041-11-08T18:00:00+08:00',
        'end_at': '2041-11-08T21:00:00+08:00',
        'buffer_minutes': 10,
    }).json()
    unscheduled_ids = {item['task_id']: item['reason'] for item in evening['unscheduled']}
    assert admin_task['id'] in unscheduled_ids
    assert '08:30–17:30' in unscheduled_ids[admin_task['id']]
    assert any(item['task_id'] == lib_task['id'] for item in evening['items'])


def test_smart_schedule_chains_same_location_errands_to_save_buffer(client):
    # Tight 50-minute window with 15-minute travel buffer:
    # Naive scheduler requires 25 + 15 + 25 = 65 min and drops task B.
    # Smart errand chaining recognizes 图书馆 and 图书馆三楼 share zone 图书馆 -> 25 + 0 + 25 = 50 min!
    first = _create_task(client, '归还借阅图书', 25, deadline='2042-05-10T10:50:00+08:00', location='图书馆')
    second = _create_task(client, '借阅参考教材', 25, deadline='2042-05-10T10:50:00+08:00', location='图书馆三楼')

    plan = client.post('/plans/generate', json={
        'start_at': '2042-05-10T10:00:00+08:00',
        'end_at': '2042-05-10T10:50:00+08:00',
        'buffer_minutes': 15,
    }).json()

    assert len(plan['items']) == 2
    assert {item['task_id'] for item in plan['items']} == {first['id'], second['id']}
    assert plan['items'][0]['start_at'] == '2042-05-10T02:00:00+00:00'
    assert plan['items'][1]['start_at'] == '2042-05-10T02:25:00+00:00'
    assert plan['items'][1]['chained_with_previous'] is True
    assert plan['items'][1]['buffer_saved_minutes'] == 15
    assert plan['metrics']['saved_buffer_minutes'] == 15
    assert plan['metrics']['chained_pairs'] == 1
    assert any('顺路连办' in w for w in plan['warnings'])


def test_text_only_llm_handles_pure_image_without_blind_call(client, monkeypatch):
    monkeypatch.setenv('LLM_API_KEY', 'fake-deepseek-key')
    monkeypatch.setenv('LLM_BASE_URL', 'https://api.deepseek.com/v1')
    monkeypatch.setenv('LLM_MODEL', 'deepseek-chat')

    health = client.get('/health').json()
    assert health['llm_configured'] is True
    assert health['vision_enabled'] is False

    called = []

    def should_not_be_called(**kwargs):
        called.append(kwargs)
        raise AssertionError('Text-only model should not be called on pure image source')

    monkeypatch.setattr(llm_extractor, 'call_openai_compatible_chat', should_not_be_called)

    src = client.post('/sources', json={'image_data': TINY_PNG_B64, 'image_mime': 'image/png'}).json()
    result = client.post(f"/sources/{src['id']}/extract").json()
    assert called == []
    assert result['extractor'] == 'rules-v1'
    assert len(result['candidates']) == 1
    assert any('仅支持文本' in u for u in result['candidates'][0]['uncertainties'])


def test_utc_z_window_and_high_priority_deadline_protection(client):
    # Web .toISOString() sends Z timestamps: 01:00Z-10:00Z == 09:00-18:00 Asia/Shanghai
    chore1 = _create_task(client, '普通杂事甲', 40, deadline=None, priority='normal')
    chore2 = _create_task(client, '普通杂事乙', 40, deadline=None, priority='normal')
    urgent = _create_task(client, '高优紧急答辩准备', 180, deadline='2046-11-09T02:00:00+08:00', priority='high')

    # Tight 180m window: must NEVER drop high-priority deadline task to fit 2 unurgent chores
    night_plan = client.post('/plans/generate', json={
        'start_at': '2046-11-08T23:00:00+08:00',
        'end_at': '2046-11-09T02:00:00+08:00',
        'buffer_minutes': 0,
    }).json()
    assert [item['task_id'] for item in night_plan['items']] == [urgent['id']]
    assert {item['task_id'] for item in night_plan['unscheduled']} >= {chore1['id'], chore2['id']}

    # Daytime Beijing window sent as UTC 'Z' must schedule cleanly at 09:00+08:00 (01:00Z), not blocked as rest hours
    day_task = _create_task(client, '上午去图书馆还书', 30, deadline='2043-06-01T12:00:00+08:00', location='图书馆')
    day_plan = client.post('/plans/generate', json={
        'start_at': '2043-06-01T01:00:00.000Z',
        'end_at': '2043-06-01T10:00:00.000Z',
        'buffer_minutes': 10,
        'timezone': 'Asia/Shanghai',
    }).json()
    day_item = next(item for item in day_plan['items'] if item['task_id'] == day_task['id'])
    assert datetime.fromisoformat(day_item['start_at']) == datetime.fromisoformat('2043-06-01T09:00:00+08:00')


def test_local_ocr_normalization_and_screenshot_to_llm_pipeline(client, monkeypatch):
    raw_win_ocr = '通 知 ： 明 天 下 午 五 点 前 去 北 门 菜 鸟 驿 站 取 快 递\n取 件 码 12 一 3 一 456 ， 预 计 半 小 时 。'
    normalized = ocr_mod.normalize_ocr_text(raw_win_ocr)
    assert '通知：明天下午五点前去北门菜鸟驿站取快递' in normalized
    assert '12-3-456' in normalized

    # 1. Offline rules + OCR path (rules-ocr-v1)
    monkeypatch.setattr(
        ocr_mod,
        'extract_text_from_image',
        lambda data, mime: ('明天下午五点前去北门菜鸟驿站取快递，预计半小时，取件码 12-3-456', 'windows-ocr'),
    )
    src = client.post('/sources', json={'image_data': TINY_PNG_B64, 'image_mime': 'image/png'}).json()
    res_rules = client.post(f"/sources/{src['id']}/extract").json()
    assert res_rules['extractor'] == 'rules-ocr-v1'
    assert res_rules['ocr_engine'] == 'windows-ocr'
    assert '北门菜鸟驿站' in res_rules['ocr_text']
    cand = res_rules['candidates'][0]
    assert cand['location'] == '北门菜鸟驿站'
    assert cand['duration_minutes'] == 30
    assert '取件码：12-3-456' in cand['notes']

    # 2. Text-only DeepSeek + OCR hybrid path (llm-ocr-v1)
    monkeypatch.setenv('LLM_API_KEY', 'fake-deepseek-key')
    monkeypatch.setenv('LLM_BASE_URL', 'https://api.deepseek.com/v1')
    monkeypatch.setenv('LLM_MODEL', 'deepseek-chat')

    def fake_deepseek(**kwargs):
        assert kwargs['image_data'] is None
        assert '北门菜鸟驿站' in kwargs['user_prompt']
        return json.dumps({
            'candidates': [{
                'title': '去北门菜鸟驿站取快递',
                'deadline': '2040-11-09T17:00:00+08:00',
                'location': '北门菜鸟驿站',
                'duration_minutes': 30,
                'priority': 'normal',
                'notes': '取件码：12-3-456',
                'tags': ['快递'],
                'evidence': '明天下午五点前去北门菜鸟驿站取快递，预计半小时，取件码 12-3-456',
                'original_time_expression': '明天下午五点前',
                'confidence': 0.93,
                'uncertainties': [],
            }]
        }, ensure_ascii=False)

    monkeypatch.setattr(llm_extractor, 'call_openai_compatible_chat', fake_deepseek)
    src2 = client.post('/sources', json={'image_data': TINY_PNG_B64, 'image_mime': 'image/png'}).json()
    res_llm = client.post(f"/sources/{src2['id']}/extract").json()
    assert res_llm['extractor'] == 'llm-ocr-v1'
    assert res_llm['ocr_text'] is not None
    assert res_llm['candidates'][0]['title'] == '去北门菜鸟驿站取快递'
    assert res_llm['candidates'][0]['evidence_grounded'] is True


