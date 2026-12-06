import { test, expect } from '@playwright/test';
import { signIn } from './sign-in.js';

async function connect(page) {
  await page.goto('/');
  await signIn(page);
  await page.getByRole('button', { name: '我的任务', exact: true }).click();
  await expect(page.getByRole('heading', { name: '我的任务', exact: true })).toBeVisible();
}

test('文字到确认、编辑与完成，保留另一候选的编辑', async ({ page }) => {
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  await connect(page);
  await page.getByRole('button', { name: '新增事务', exact: true }).click();
  await page.getByLabel('生活信息', { exact: true }).fill('明天下午五点前去图书馆还书；周五之前取快递');
  await page.getByRole('button', { name: '提取候选任务', exact: true }).click();
  const first = page.locator('form[data-candidate="0"]');
  const second = page.locator('form[data-candidate="1"]');
  await expect(first.getByLabel('任务名称', { exact: true })).toHaveValue('归还图书');
  await second.getByLabel('地点', { exact: true }).fill('南门驿站');
  await first.getByLabel('任务名称', { exact: true }).fill('归还借阅的两本书');
  await first.getByLabel('预计耗时（分钟）', { exact: true }).fill('15');
  await first.getByRole('button', { name: '确认并保存', exact: true }).click();
  await expect(first.getByLabel('任务名称', { exact: true })).toBeDisabled();
  await expect(second.getByLabel('地点', { exact: true })).toHaveValue('南门驿站');
  await second.getByRole('button', { name: '确认并保存', exact: true }).click();
  await expect(second.getByLabel('任务名称', { exact: true })).toBeDisabled();
  await page.getByRole('button', { name: '我的任务', exact: true }).click();
  await page.getByRole('button', { name: '查看任务：归还借阅的两本书', exact: true }).click();
  await page.getByLabel('任务名称', { exact: true }).fill('归还两本书（已修改）');
  await page.getByRole('button', { name: '保存修改', exact: true }).click();
  await expect(page.getByRole('heading', { name: '归还两本书（已修改）', exact: true })).toBeVisible();
  await page.getByRole('button', { name: '标记完成', exact: true }).click();
  await expect(page.getByRole('button', { name: '恢复待办', exact: true })).toBeVisible();
  await page.getByRole('button', { name: '查看原始来源', exact: true }).click();
  await expect(first.getByLabel('任务名称', { exact: true })).toHaveValue('归还两本书（已修改）');
  await expect(first.getByLabel('任务名称', { exact: true })).toBeDisabled();
  await page.screenshot({ path: '../docs/screenshots/web-confirmation.png', fullPage: true });
  await page.getByRole('button', { name: '我的任务', exact: true }).click();
  await page.getByLabel('搜索任务', { exact: true }).fill('借不到的书');
  await expect(page.getByText('没有找到匹配的任务', { exact: true })).toBeVisible();
  await page.getByLabel('搜索任务', { exact: true }).fill('');
  await page.screenshot({ path: '../docs/screenshots/web-desktop.png', fullPage: true });
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(page.getByRole('heading', { name: '我的任务', exact: true })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await page.screenshot({ path: '../docs/screenshots/web-mobile.png', fullPage: true });
  expect(errors).toEqual([]);
});

test('密码错误与退出登录不会暴露任务', async ({ page }) => {
  await page.goto('/');
  await page.getByLabel('账号', { exact: true }).fill('web-owner');
  await page.getByLabel('密码', { exact: true }).fill('wrong-password');
  await page.getByRole('button', { name: '登录工作空间', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('账号或密码不正确');
  await signIn(page);
  await page.getByRole('button', { name: '断开连接', exact: true }).click();
  await expect(page.getByRole('heading', { name: '登录你的工作空间', exact: true })).toBeVisible();
  expect((await page.request.get('/tasks')).status()).toBe(401);
  await expect(page.getByText('归还两本书（已修改）', { exact: true })).toHaveCount(0);
});

test('来源按纯文本显示，删除前确认，级联清理对应任务', async ({ page, request }) => {
  const response = await request.post('/sources', {
    headers: { 'X-API-Key': 'web-test-token' },
    data: { text: '<img src=x onerror="window.untrusted=true">明天还书' }
  });
  const source = await response.json();
  try {
    await connect(page);
    await page.getByRole('button', { name: '信息收集箱', exact: true }).click();
    await expect(page.locator('.source-text').filter({ hasText: '<img src=x' }).first()).toBeVisible();
    expect(await page.evaluate(() => window.untrusted)).toBeUndefined();
    expect(await page.locator('.source-text img').count()).toBe(0);
    const row = page.locator(`[data-source-row="${source.id}"]`);
    await row.getByRole('button', { name: '删除来源', exact: true }).click();
    await page.getByRole('button', { name: '取消', exact: true }).click();
    await expect(row).toBeVisible();
    await row.getByRole('button', { name: '删除来源', exact: true }).click();
    await page.getByRole('button', { name: '确认删除', exact: true }).click();
    await expect(row).toHaveCount(0);
  } finally {
    await request.delete(`/sources/${source.id}`, { headers: { 'X-API-Key': 'web-test-token' } });
  }
});

const apiHeaders = { 'X-API-Key': 'web-test-token' };
async function createTask(request, title, deadline = null, duration_minutes = null) {
  const source = await (await request.post('/sources', { headers: apiHeaders, data: { text: '明天下午五点前还书' } })).json();
  await request.post(`/sources/${source.id}/extract`, { headers: apiHeaders });
  return (await request.post(`/sources/${source.id}/candidates/0/confirm`, { headers: apiHeaders, data: { title, location: '旧地点', deadline, duration_minutes } })).json();
}

test('来源创建响应丢失后重试不产生第二条来源', async ({ page, request }) => {
  await connect(page);
  const before = (await (await request.get('/sources', { headers: apiHeaders })).json()).length;
  let drop = true;
  await page.route('**/sources', async route => {
    if (route.request().method() === 'POST' && drop) {
      drop = false;
      await route.fetch();
      await route.abort('failed');
    } else await route.continue();
  });
  await page.getByRole('button', { name: '新增事务', exact: true }).click();
  await page.getByLabel('生活信息', { exact: true }).fill('明天下午五点前还书');
  await page.getByRole('button', { name: '提取候选任务', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('无法连接');
  await page.getByRole('button', { name: '重试', exact: true }).click();
  await expect(page.getByRole('heading', { name: '确认候选任务', exact: true })).toBeVisible();
  expect((await (await request.get('/sources', { headers: apiHeaders })).json()).length).toBe(before + 1);
});

test('固定日程到排程、局部调整、取消和确认形成完整闭环', async ({ page, request }) => {
  const book = await createTask(request, '排程还书', '2040-11-08T12:00:00+08:00', 30);
  const parcel = await createTask(request, '排程快递', '2040-11-08T17:00:00+08:00', 20);
  await connect(page);
  await page.getByRole('button', { name: '生活计划', exact: true }).click();
  await page.getByLabel('安排开始', { exact: true }).fill('2040-11-08T09:00');
  await page.getByLabel('安排结束', { exact: true }).fill('2040-11-08T18:00');
  await page.getByLabel('日程名称', { exact: true }).fill('固定课程');
  await page.getByLabel('日程开始', { exact: true }).fill('2040-11-08T09:00');
  await page.getByLabel('日程结束', { exact: true }).fill('2040-11-08T10:00');
  await page.getByRole('button', { name: '保存固定日程', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('日程已保存');
  await page.getByRole('button', { name: '生成安排方案', exact: true }).click();
  const proposal = page.locator('[data-plan-kind="proposal"]');
  await expect(proposal.getByText('排程还书', { exact: true }).first()).toBeVisible();
  expect((await (await request.get('/plans/state', { headers: apiHeaders })).json()).confirmed).toBeNull();
  await page.getByRole('button', { name: '确认方案', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('计划已确认');
  const before = (await (await request.get('/plans/state', { headers: apiHeaders })).json()).confirmed;
  const savedParcel = before.items.find(item => item.task_id === parcel.id);
  await page.getByRole('button', { name: '编辑日程：固定课程', exact: true }).click();
  await page.getByLabel('日程结束', { exact: true }).fill('2040-11-08T10:20');
  await page.getByRole('button', { name: '保存固定日程', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('日程已保存');
  await page.getByRole('button', { name: '局部调整', exact: true }).click();
  await expect(proposal.getByText('时间调整', { exact: true }).first()).toBeVisible();
  await page.getByRole('button', { name: '取消方案', exact: true }).click();
  await expect(proposal).toHaveCount(0);
  expect((await (await request.get('/plans/state', { headers: apiHeaders })).json()).confirmed.id).toBe(before.id);
  await page.getByRole('button', { name: '局部调整', exact: true }).click();
  await expect(proposal).toBeVisible();
  await page.getByRole('button', { name: '确认方案', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('计划已确认');
  const after = (await (await request.get('/plans/state', { headers: apiHeaders })).json()).confirmed;
  expect(after.items.find(item => item.task_id === parcel.id).start_at).toBe(savedParcel.start_at);
  expect(after.items.find(item => item.task_id === book.id).start_at).not.toBe(before.items.find(item => item.task_id === book.id).start_at);
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.screenshot({ path: '../docs/screenshots/web-planning.png', fullPage: true });
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.screenshot({ path: '../docs/screenshots/web-planning-mobile.png', fullPage: true });
});

test('固定日程仅提交改动字段，陈旧排程不能确认', async ({ page, request }) => {
  const item = await createTask(request, '方案时效验证', '2042-11-08T18:00:00+08:00', 30);
  const response = await request.post('/calendar/events', { headers: apiHeaders, data: { title: '跨端课程', start_at: '2042-11-08T09:00:00+08:00', end_at: '2042-11-08T10:00:00+08:00' } });
  const fixed = await response.json();
  await connect(page);
  await page.getByRole('button', { name: '生活计划', exact: true }).click();
  await page.getByRole('button', { name: '编辑日程：跨端课程', exact: true }).click();
  await page.getByLabel('日程名称', { exact: true }).fill('跨端课程改名');
  await request.patch(`/calendar/events/${fixed.id}`, { headers: apiHeaders, data: { start_at: '2042-11-08T15:00:00+08:00', end_at: '2042-11-08T16:00:00+08:00' } });
  await page.getByRole('button', { name: '保存固定日程', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('日程已保存');
  const saved = (await (await request.get('/calendar/events', { headers: apiHeaders })).json()).find(e => e.id === fixed.id);
  expect(new Date(saved.start_at).toISOString()).toBe('2042-11-08T07:00:00.000Z');
  await page.getByLabel('安排开始', { exact: true }).fill('2042-11-08T09:00');
  await page.getByLabel('安排结束', { exact: true }).fill('2042-11-08T18:00');
  await page.getByRole('button', { name: '生成安排方案', exact: true }).click();
  await expect(page.locator('[data-plan-kind="proposal"]')).toBeVisible();
  await request.patch(`/tasks/${item.id}`, { headers: apiHeaders, data: { duration_minutes: 60 } });
  await page.getByRole('button', { name: '确认方案', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('任务或日程已变化');
  await page.getByRole('button', { name: '刷新数据', exact: true }).click();
  await expect(page.getByRole('button', { name: '确认方案', exact: true })).toBeDisabled();
  await page.getByRole('button', { name: '取消方案', exact: true }).click();
  await expect(page.locator('[data-plan-kind="proposal"]')).toHaveCount(0);
});

for (const [name, original, zone] of [['秒与微秒', '2026-11-09T17:00:59.123456+08:00', 'Asia/Shanghai'], ['夏令时重叠', '2026-11-01T01:30:00-05:00', 'America/New_York']]) {
  test(`只修改名称时保留截止时间的${name}`, async ({ browser, request }) => {
    const task = await createTask(request, `时间验证-${name}`, original);
    const context = await browser.newContext({ timezoneId: zone });
    const page = await context.newPage();
    try {
      await connect(page);
      await page.getByRole('button', { name: `查看任务：${task.title}`, exact: true }).click();
      await page.getByLabel('任务名称', { exact: true }).fill(`${task.title}-修改`);
      await page.getByRole('button', { name: '保存修改', exact: true }).click();
      await expect(page.getByRole('status')).toContainText('任务修改已保存');
      const saved = (await (await request.get('/tasks', { headers: apiHeaders })).json()).find(item => item.id === task.id);
      expect(saved.deadline).toBe(original);
    } finally { await context.close(); }
  });
}

test('跨端刷新合并未修改的字段，保存名称不覆盖新地点', async ({ page, request }) => {
  const task = await createTask(request, '跨端刷新验证');
  await connect(page);
  await page.getByRole('button', { name: `查看任务：${task.title}`, exact: true }).click();
  await page.getByLabel('任务名称', { exact: true }).fill('我正在修改的名称');
  await request.patch(`/tasks/${task.id}`, { headers: apiHeaders, data: { location: '另一端更新的地点' } });
  await page.getByRole('button', { name: '刷新数据', exact: true }).click();
  await expect(page.getByLabel('地点', { exact: true })).toHaveValue('另一端更新的地点');
  await expect(page.getByLabel('任务名称', { exact: true })).toHaveValue('我正在修改的名称');
  await page.getByRole('button', { name: '保存修改', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('任务修改已保存');
  const saved = (await (await request.get('/tasks', { headers: apiHeaders })).json()).find(item => item.id === task.id);
  expect(saved.location).toBe('另一端更新的地点');
  expect(saved.title).toBe('我正在修改的名称');
});

test('关键核对、新消息更新旧任务、差异和来源记录形成闭环', async ({ page, request }) => {
  const old = await createTask(request, '归还图书（Web变更验证）', '2040-11-08T17:00:00+08:00', 30);
  const count = (await (await request.get('/tasks', { headers: apiHeaders })).json()).length;
  await connect(page);
  await page.getByRole('button', { name: '新增事务', exact: true }).click();
  await page.getByLabel('生活信息', { exact: true }).fill('还书改到周五下午');
  await page.getByRole('button', { name: '提取候选任务', exact: true }).click();
  const form = page.locator('form[data-candidate="0"]');
  await expect(form.locator('[data-questions]')).toContainText('这件事预计需要多少分钟');
  await page.screenshot({ path: '../docs/screenshots/web-key-questions.png', fullPage: true });
  await form.getByLabel('预计耗时（分钟）', { exact: true }).fill('30');
  await expect(form.locator('[data-questions]')).not.toContainText('这件事预计需要多少分钟');
  await form.getByLabel('截止时间', { exact: true }).fill('2040-11-08T12:00');
  await form.getByLabel('这条消息如何处理', { exact: true }).selectOption(old.id);
  await form.getByLabel('更新截止时间', { exact: true }).check();
  await expect(form.locator('[data-update-preview]')).toContainText('12:00');
  await page.screenshot({ path: '../docs/screenshots/web-update-preview.png', fullPage: true });
  await form.getByRole('button', { name: '更新所选任务', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('任务已更新');
  const tasks = await (await request.get('/tasks', { headers: apiHeaders })).json();
  expect(tasks).toHaveLength(count);
  const saved = tasks.find(t => t.id === old.id);
  expect(saved.title).toBe(old.title);
  expect(saved.duration_minutes).toBe(30);
  expect(new Date(saved.deadline).toISOString()).toBe('2040-11-08T04:00:00.000Z');
  await page.getByRole('button', { name: '我的任务', exact: true }).click();
  await page.getByRole('button', { name: `查看任务：${old.title}`, exact: true }).click();
  await expect(page.getByText('消息变更记录', { exact: true })).toBeVisible();
  await expect(page.locator('[data-update-history]')).toContainText('还书改到周五下午');
  await page.screenshot({ path: '../docs/screenshots/web-task-update.png', fullPage: true });
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});

test('陈旧的消息更新被拒绝且保留用户输入', async ({ page, request }) => {
  const old = await createTask(request, '跨端变更保留验证', '2041-11-08T17:00:00+08:00', 30);
  await connect(page);
  await page.getByRole('button', { name: '新增事务', exact: true }).click();
  await page.getByLabel('生活信息', { exact: true }).fill('截止调整通知');
  await page.getByRole('button', { name: '提取候选任务', exact: true }).click();
  const form = page.locator('form[data-candidate="0"]');
  await form.getByLabel('截止时间', { exact: true }).fill('2041-11-08T12:00');
  await form.getByLabel('这条消息如何处理', { exact: true }).selectOption(old.id);
  await form.getByLabel('更新截止时间', { exact: true }).check();
  await request.patch(`/tasks/${old.id}`, { headers: apiHeaders, data: { location: '另一端最新地点' } });
  await form.getByRole('button', { name: '更新所选任务', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('任务已变化');
  await expect(form.getByLabel('截止时间', { exact: true })).toHaveValue('2041-11-08T12:00');
  await expect(form.getByLabel('更新截止时间', { exact: true })).toBeChecked();
  const saved = (await (await request.get('/tasks', { headers: apiHeaders })).json()).find(t => t.id === old.id);
  expect(saved.deadline).toBe(old.deadline);
  expect(saved.location).toBe('另一端最新地点');
  await page.getByRole('button', { name: '刷新数据', exact: true }).click();
  await form.getByRole('button', { name: '使用最新版本重新核对', exact: true }).click();
  await form.getByRole('button', { name: '更新所选任务', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('任务已更新');
  const after = (await (await request.get('/tasks', { headers: apiHeaders })).json()).find(t => t.id === old.id);
  expect(new Date(after.deadline).toISOString()).toBe('2041-11-08T04:00:00.000Z');
  expect(after.location).toBe('另一端最新地点');
});

test('比较保留与重新安排并确认用户选择的策略', async ({ page, request }) => {
  const old = await createTask(request, '取舍比较原任务', '2048-11-08T10:00:00+08:00', 30);
  const settings = { start_at: '2048-11-08T09:00:00+08:00', end_at: '2048-11-08T10:00:00+08:00', buffer_minutes: 10 };
  const before = await (await request.post('/plans/generate', { headers: apiHeaders, data: settings })).json();
  await request.post(`/plans/${before.id}/confirm`, { headers: apiHeaders });
  const urgent = await createTask(request, '取舍比较紧急任务', '2048-11-08T09:20:00+08:00', 20);
  await connect(page);
  await page.getByRole('button', { name: '生活计划', exact: true }).click();
  await page.getByRole('button', { name: '局部调整', exact: true }).click();
  const proposal = page.locator('[data-plan-kind="proposal"]');
  await expect(proposal.getByRole('button', { name: '保留原安排', exact: true })).toBeVisible();
  await proposal.getByRole('button', { name: '重新安排', exact: true }).click();
  await expect(proposal.locator('[data-plan-metrics]')).toContainText('已安排 2 项');
  await expect(proposal.locator('[data-plan-metrics]')).toContainText('移动 1 项');
  await page.screenshot({ path: '../docs/screenshots/web-plan-options.png', fullPage: true });
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.screenshot({ path: '../docs/screenshots/web-plan-options-mobile.png', fullPage: true });
  let dropConfirmation = true;
  await page.route('**/plans/*/confirm', async route => {
    if (dropConfirmation) { dropConfirmation = false; await route.fetch(); await route.abort('failed'); }
    else await route.continue();
  });
  await proposal.getByRole('button', { name: '确认方案', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('无法连接');
  await page.getByRole('button', { name: '重试', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('计划已确认');
  const confirmed = (await (await request.get('/plans/state', { headers: apiHeaders })).json()).confirmed;
  expect(confirmed.selected_option).toBe('rebuild');
  expect(confirmed.items.map(item => item.task_id)).toEqual([urgent.id, old.id]);
});

test('更新目标被删除后不会悄悄改成创建任务', async ({ page, request }) => {
  const old = await createTask(request, '即将删除的更新目标', null, 30);
  await connect(page);
  await page.getByRole('button', { name: '新增事务', exact: true }).click();
  await page.getByLabel('生活信息', { exact: true }).fill('变更目标地点');
  await page.getByRole('button', { name: '提取候选任务', exact: true }).click();
  const form = page.locator('form[data-candidate="0"]');
  await form.getByLabel('这条消息如何处理', { exact: true }).selectOption(old.id);
  await form.getByLabel('更新地点', { exact: true }).check();
  await form.getByLabel('地点', { exact: true }).fill('新的地点');
  await request.delete(`/tasks/${old.id}`, { headers: apiHeaders });
  const count = (await (await request.get('/tasks', { headers: apiHeaders })).json()).length;
  await page.getByRole('button', { name: '刷新数据', exact: true }).click();
  await expect(form.locator('[data-update-preview]')).toContainText('目标任务已不存在');
  await form.getByRole('button', { name: '更新所选任务', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('目标任务已不存在');
  expect((await (await request.get('/tasks', { headers: apiHeaders })).json()).length).toBe(count);
});

test('消息更新响应丢失后重试只保留一条变更记录', async ({ page, request }) => {
  const old = await createTask(request, '响应丢失更新验证', null, 30);
  await connect(page);
  await page.getByRole('button', { name: '新增事务', exact: true }).click();
  await page.getByLabel('生活信息', { exact: true }).fill('变更耗时通知');
  await page.getByRole('button', { name: '提取候选任务', exact: true }).click();
  const form = page.locator('form[data-candidate="0"]');
  await form.getByLabel('这条消息如何处理', { exact: true }).selectOption(old.id);
  await form.getByLabel('更新预计耗时', { exact: true }).check();
  await form.getByLabel('预计耗时（分钟）', { exact: true }).fill('45');
  let drop = true;
  await page.route('**/update-task', async route => {
    if (drop) { drop = false; await route.fetch(); await route.abort('failed'); }
    else await route.continue();
  });
  await form.getByRole('button', { name: '更新所选任务', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('无法连接');
  await page.getByRole('button', { name: '重试', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('任务已更新');
  const history = await (await request.get(`/tasks/${old.id}/updates`, { headers: apiHeaders })).json();
  expect(history).toHaveLength(1);
  expect(history[0].after_data.duration_minutes).toBe(45);
});

test('另一端已将候选用于更新时新建会报冲突并保留草稿', async ({ page, request }) => {
  const old = await createTask(request, '候选处理方式冲突验证', null, 30);
  await connect(page);
  await page.getByRole('button', { name: '新增事务', exact: true }).click();
  await page.getByLabel('生活信息', { exact: true }).fill('同一候选处理方式冲突通知');
  await page.getByRole('button', { name: '提取候选任务', exact: true }).click();
  const form = page.locator('form[data-candidate="0"]');
  await form.getByLabel('任务名称', { exact: true }).fill('我的新建草稿');
  const incoming = (await (await request.get('/sources', { headers: apiHeaders })).json()).find(s => s.text === '同一候选处理方式冲突通知');
  const applied = await request.post(`/sources/${incoming.id}/candidates/0/update-task`, { headers: apiHeaders, data: { task_id: old.id, expected_revision: old.revision, fields: { duration_minutes: 40 } } });
  expect(applied.status()).toBe(200);
  await form.getByRole('button', { name: '确认并保存', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('已被用于更新');
  await expect(form.getByLabel('任务名称', { exact: true })).toHaveValue('我的新建草稿');
  await expect(form.getByLabel('任务名称', { exact: true })).toBeEnabled();
});
