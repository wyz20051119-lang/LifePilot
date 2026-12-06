import { test, expect } from '@playwright/test';
import { signIn } from './sign-in.js';

const headers = { 'X-API-Key': 'web-test-token' };
const nav = (page, name) => page.getByRole('navigation', { name: '主要导航' }).getByRole('button', { name, exact: true });

test('操作按钮有按压反馈，手机编辑弹层从底部出现并保留可见操作', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await signIn(page);
  const trigger = page.getByRole('button', { name: '快速新增', exact: true });
  await trigger.hover();
  await page.mouse.down();
  await expect.poll(() => trigger.evaluate(el => getComputedStyle(el).scale)).toBe('0.96');
  await page.mouse.up();
  const editor = page.getByRole('dialog', { name: '快速新增任务' });
  await expect(editor).toBeVisible();
  await expect.poll(() => editor.evaluate(el => el.getBoundingClientRect().bottom)).toBe(844);
  await expect(editor.getByRole('button', { name: '保存任务' })).toBeInViewport();
  await page.keyboard.press('Escape');
  await expect(editor).toBeHidden();
  await expect(trigger).toBeFocused();
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await page.keyboard.press('Space');
  await expect(editor).toBeVisible();
  await expect(editor).toHaveCSS('animation-name', 'none');
});

test('聚光跟随卡片内的鼠标并随系统减弱动效关闭', async ({ page }) => {
  await page.goto('/');
  await signIn(page);
  const overview = page.getByRole('region', { name: '今天的安排', exact: true });
  const timeline = page.getByRole('region', { name: '当日时间线', exact: true });
  const lightX = card => card.evaluate(element => parseFloat(element.style.getPropertyValue('--spotlight-x')));
  await overview.hover({ position: { x: 24, y: 40 } });
  await expect(overview).toHaveClass(/spotlight-lit/);
  const left = await lightX(overview);
  await overview.hover({ position: { x: 240, y: 40 } });
  await expect.poll(() => lightX(overview)).toBeGreaterThan(left + 10);
  const rim = await overview.evaluate(element => getComputedStyle(element, '::after').backgroundImage);
  expect(rim).toContain('radial-gradient');
  await timeline.hover({ position: { x: 32, y: 42 } });
  await expect(timeline).toHaveClass(/spotlight-lit/);
  await expect(overview).not.toHaveClass(/spotlight-lit/);
  await nav(page, '我的任务').click();
  const pageHeading = page.locator('.page-head');
  await pageHeading.hover();
  await expect(pageHeading).toHaveClass(/spotlight-lit/);
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await expect(pageHeading).not.toHaveClass(/spotlight-lit/);
  await pageHeading.hover();
  await expect(pageHeading).not.toHaveClass(/spotlight-lit/);
});

test('优先任务可拖动和键盘排序，主题与日历开关可保存', async ({ page, request }) => {
  for (const title of ['动效排序甲', '动效排序乙']) {
    const response = await request.post('/tasks', { headers, data: {
      title, priority: 'high', deadline: '2020-09-06T10:00:00+08:00'
    } });
    expect(response.status()).toBe(201);
  }
  await page.goto('/');
  await signIn(page);
  const list = page.locator('.priority-order');
  const first = list.locator('[data-priority-id]').first();
  const last = list.locator('[data-priority-id]').last();
  expect(await list.locator('[data-priority-id]').count()).toBeGreaterThan(1);
  const lastId = await last.getAttribute('data-priority-id');
  const origin = await last.locator('.priority-open').boundingBox();
  const destination = await first.boundingBox();
  await page.mouse.move(origin.x + origin.width / 2, origin.y + origin.height / 2);
  await page.mouse.down();
  await page.mouse.move(origin.x + origin.width / 2, destination.y + 4, { steps: 6 });
  await page.mouse.up();
  await expect(first).toHaveAttribute('data-priority-id', lastId);
  await expect(page.getByRole('heading', { name: '今天的安排', exact: true })).toBeVisible();
  await first.locator('[data-priority-grip]').press('ArrowDown');
  await expect(list.locator('[data-priority-id]').nth(1)).toHaveAttribute('data-priority-id', lastId);
  const priorityTitle = await first.locator('.priority-open strong').innerText();
  await first.locator('.priority-open').click();
  await expect(page.getByRole('heading', { name: priorityTitle, exact: true })).toBeVisible();
  await nav(page, '今日总览').click();
  await page.reload();
  await expect(list.locator('[data-priority-id]').nth(1)).toHaveAttribute('data-priority-id', lastId);

  await page.getByRole('button', { name: '个人中心', exact: true }).click();
  await page.getByRole('button', { name: '切换为深色', exact: true }).click();
  await expect(page.locator('html')).toHaveAttribute('data-workspace-theme', 'dark');
  await expect(page.locator('html')).not.toHaveClass(/theme-reveal/);
  const showTasks = page.getByRole('switch', { name: '在周日历显示安排的任务' });
  const showCompleted = page.getByRole('switch', { name: '在周日历显示已完成的安排' });
  await showTasks.uncheck();
  await expect(showCompleted).toBeDisabled();
  await expect(showCompleted).toBeChecked();
  await showTasks.check();
  await expect(showCompleted).toBeEnabled();
  expect(await showCompleted.isChecked()).toBe(true);
  await page.reload();
  await expect(page.locator('html')).toHaveAttribute('data-workspace-theme', 'dark');
  await page.getByRole('button', { name: '个人中心', exact: true }).click();
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await page.getByRole('button', { name: '切换为浅色', exact: true }).click();
  await expect(page.locator('html')).toHaveAttribute('data-workspace-theme', 'light');
  await expect(page.locator('html')).not.toHaveClass(/theme-reveal/);
});

test('批量勾选只更新待确认字段，候选进度与排程滑杆反映实际值', async ({ page, request }) => {
  const response = await request.post('/tasks', { headers, data: { title: '动效验收任务', notes: '保留原备注' } });
  expect(response.status()).toBe(201);
  const task = await response.json();
  await page.goto('/');
  await signIn(page);
  await nav(page, '信息收集箱').click();
  const details = page.locator('details.expandable-text');
  await details.locator('summary').click();
  await expect(details).toHaveAttribute('open', '');
  await details.locator('summary').click();
  await expect(details).not.toHaveAttribute('open', '');
  await page.getByLabel('生活信息', { exact: true }).fill('明天下午五点前去图书馆还书；周五之前取快递');
  await page.getByRole('button', { name: '提取候选任务', exact: true }).click();
  const progress = page.getByRole('progressbar', { name: '候选确认进度' });
  await expect(progress).toHaveAttribute('aria-valuemax', '2');
  await expect(progress).toHaveAttribute('aria-valuenow', '0');
  const candidate = page.locator('[data-candidate="0"]');
  const target = candidate.getByLabel('这条消息如何处理', { exact: true });
  await target.selectOption(task.id);
  await candidate.getByRole('button', { name: '全选字段', exact: true }).click();
  await expect(candidate.locator('[name="update_field"]:checked')).toHaveCount(7);
  await expect(progress).toHaveAttribute('aria-valuenow', '0');
  await candidate.getByRole('button', { name: '取消全选', exact: true }).click();
  await expect(candidate.locator('[name="update_field"]:checked')).toHaveCount(0);
  await target.selectOption('');
  await candidate.getByRole('button', { name: '确认并保存', exact: true }).click();
  await expect(progress).toHaveAttribute('aria-valuenow', '1');
  expect((await (await request.get('/tasks', { headers })).json()).find(item => item.id === task.id).notes).toBe('保留原备注');
  await nav(page, '生活计划').click();
  const slider = page.getByRole('slider', { name: '缓冲时间滑杆（每 5 分钟）' });
  const number = page.getByLabel('缓冲分钟', { exact: true });
  await slider.press('ArrowRight');
  await expect(number).toHaveValue('15');
  await number.fill('37');
  await expect(slider).toHaveValue('35');
  await expect(number).toHaveValue('37');
});
