import { test, expect } from '@playwright/test';
import { readFile } from 'node:fs/promises';
import { signIn } from './sign-in.js';
const headers = { 'X-API-Key': 'web-test-token' };
test('已初始化的登录页只要求账号和密码', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByLabel('账号', { exact: true })).toBeVisible();
  await expect(page.getByLabel('密码', { exact: true })).toHaveAttribute('autocomplete', 'current-password');
  await expect(page.getByLabel('旧访问密钥', { exact: true })).toHaveCount(0);
});
test('成功提示短暂显示后淡出，重复操作重新计时，错误继续显示', async ({ page }) => {
  await page.goto('/');
  await signIn(page);
  await page.clock.install();
  const refresh = page.getByRole('button', { name: '刷新数据', exact: true });
  const notice = page.getByRole('status').filter({ hasText: '工作空间已更新' });
  await refresh.click();
  await expect(notice).toBeVisible();
  await page.clock.fastForward(1100);
  await refresh.click();
  await expect(notice).toBeVisible();
  await page.clock.fastForward(900);
  await expect(notice).toBeVisible();
  await page.clock.fastForward(400);
  const exit = await notice.evaluate(el => el.getAnimations().find(a => a.effect.getTiming().duration === 360)?.effect.getKeyframes());
  expect(exit?.at(-1)).toMatchObject({ opacity: '0', height: '0px' });
  await expect(notice).toHaveCount(0);
  await expect(refresh).toBeFocused();

  await page.emulateMedia({ reducedMotion: 'reduce' });
  await refresh.click();
  await expect(notice).toBeVisible();
  await page.clock.fastForward(1400);
  await expect(notice).toHaveCSS('opacity', '1');
  await page.clock.fastForward(260);
  await expect(notice).toHaveCount(0);

  await refresh.click();
  await expect(notice).toBeVisible();
  await page.getByRole('button', { name: '快速新增', exact: true }).click();
  await page.getByRole('button', { name: '关闭快速新增' }).click();
  await expect(notice).toHaveCount(0);

  await page.route('**/tasks', route => route.fulfill({ status: 503 }), { times: 1 });
  await refresh.click();
  const error = page.getByRole('alert');
  await expect(error).toContainText('数据库暂时不可用');
  await page.clock.fastForward(5000);
  await expect(error).toBeVisible();
  await expect(error.getByRole('button', { name: '重试' })).toBeVisible();
});
test('工作台数据就绪才衔接登录过场，退出和减弱动效能直接进入目标页', async ({ page }) => {
  await page.addInitScript(() => {
    const startViewTransition = document.startViewTransition.bind(document);
    document.startViewTransition = update => {
      const transition = startViewTransition(update);
      transition.ready.then(() => { document.documentElement.dataset.accessRendered = 'true'; }).catch(() => {});
      return transition;
    };
  });
  await page.goto('/');
  let release;
  const pending = new Promise(resolve => { release = resolve; });
  await page.route('**/plans/state', async route => {
    await pending;
    await route.continue();
  }, { times: 1 });
  await page.getByLabel('账号', { exact: true }).fill('web-owner');
  await page.getByLabel('密码', { exact: true }).fill('web-test-password');
  await page.getByRole('button', { name: '登录工作空间', exact: true }).click();
  try {
    await expect(page.getByRole('button', { name: '正在登录…', exact: true })).toBeDisabled();
    await expect(page.locator('.auth-wait-dots i')).toHaveCount(5);
    await expect(page.locator('.glass-shell')).toHaveCount(0);
  } finally { release(); }
  await expect(page.getByRole('heading', { name: '今天的安排', exact: true })).toBeVisible();
  await expect(page.locator('html')).toHaveAttribute('data-access-rendered', 'true');
  await expect(page.locator('html')).not.toHaveClass(/access-handoff/);
  await page.getByRole('button', { name: '断开连接', exact: true }).click();
  await expect(page.getByRole('heading', { name: '登录你的工作空间', exact: true })).toBeVisible();
  await expect(page.locator('.glass-shell')).toHaveCount(0);
  await page.locator('html').evaluate(html => { delete html.dataset.accessRendered; });
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await signIn(page);
  await expect(page.locator('html')).not.toHaveAttribute('data-access-rendered');
});
test('另一个标签页设置好账号后，可从旧设置界面返回登录', async ({ page }) => {
  await page.route('**/account/session', route => route.fulfill({ json: { initialized: false, profile: null } }), { times: 1 });
  await page.goto('/');
  await page.getByRole('button', { name: '首次设置账号' }).click();
  await page.getByLabel('旧访问密钥', { exact: true }).fill('web-test-token');
  await page.getByLabel('账号', { exact: true }).fill('web-owner');
  await page.getByLabel('密码', { exact: true }).fill('web-test-password');
  await page.getByLabel('确认密码', { exact: true }).fill('web-test-password');
  await page.getByRole('button', { name: '设置账号并登录' }).click();
  await expect(page.getByRole('alert')).toContainText('本机账号已设置');
  await expect(page.getByLabel('旧访问密钥')).toHaveCount(0);
  await signIn(page);
});
test('登录页背景自动播放且只有连接按钮，窄屏可完成连接', async ({ page }) => {
  await page.emulateMedia({ reducedMotion: 'no-preference' });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await expect(page.locator('canvas.auth-fluid')).toBeVisible();
  await expect(page.getByRole('heading', { name: '登录你的工作空间' })).toBeVisible();
  await expect(page.getByRole('img', { name: '拾序 LifePilot', exact: true })).toBeVisible();
  await expect(page.getByRole('button')).toHaveCount(1);
  const clip = { x: 20, y: 20, width: 350, height: 120 };
  const frame = await page.screenshot({ clip });
  await expect.poll(async () => (await page.screenshot({ clip })).equals(frame)).toBe(false);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await signIn(page);
  await expect(page.locator('canvas.auth-fluid')).not.toBeVisible();
  await expect(page.getByRole('heading', { name: '今天的安排', exact: true })).toBeVisible();
});
test('WebGL 不可用时自动回退到二维动效并遵循系统减弱动效设置', async ({ page }) => {
  await page.emulateMedia({ reducedMotion: 'no-preference' });
  await page.addInitScript(() => {
    const getContext = HTMLCanvasElement.prototype.getContext;
    HTMLCanvasElement.prototype.getContext = function(type, ...options) {
      return type === 'webgl' ? null : getContext.call(this, type, ...options);
    };
  });
  await page.goto('/');
  const canvas = page.locator('canvas.auth-fluid');
  await expect(canvas).toHaveAttribute('data-renderer', '2d');
  const clip = { x: 40, y: 90, width: 520, height: 590 };
  const frame = await page.screenshot({ clip });
  await expect.poll(async () => (await page.screenshot({ clip })).equals(frame)).toBe(false);
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
  const still = await page.screenshot({ clip });
  await page.mouse.move(300, 250);
  expect((await page.screenshot({ clip })).equals(still)).toBe(true);
});
async function connect(page) {
  await page.goto('/');
  await signIn(page);
}

test('个人中心保存资料，重新打开仍保留', async ({ page }) => {
  await connect(page);
  await page.getByRole('button', { name: '个人中心', exact: true }).click();
  await expect(page.getByRole('heading', { name: '账号安全', exact: true })).toBeVisible();
  await page.getByLabel('昵称', { exact: true }).fill('整理生活');
  await page.getByLabel('邮箱（选填）', { exact: true }).fill('profile@example.test');
  await page.getByLabel('简介（选填）', { exact: true }).fill('每天留一点空白');
  await page.getByRole('button', { name: '保存个人资料', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('个人资料已保存');
  await page.screenshot({ path: '../docs/screenshots/workspace-profile.png', fullPage: true });
  const breadcrumb = page.getByRole('navigation', { name: '当前位置' });
  await breadcrumb.getByRole('button', { name: '前往个人中心', exact: true }).click();
  await expect(page.getByLabel('昵称', { exact: true })).toHaveValue('整理生活');
  await breadcrumb.getByRole('button', { name: '前往生活工作台', exact: true }).click();
  await expect(page.getByRole('heading', { name: '今天的安排', exact: true })).toBeVisible();
  await page.reload();
  await page.getByRole('button', { name: '个人中心', exact: true }).click();
  await expect(page.getByLabel('昵称', { exact: true })).toHaveValue('整理生活');
  await expect(page.getByLabel('简介（选填）', { exact: true })).toHaveValue('每天留一点空白');
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(page.getByRole('heading', { name: '个人中心', exact: true })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  const second = await page.context().newPage();
  try {
    await second.goto('/');
    await expect(second.getByRole('heading', { name: '今天的安排', exact: true })).toBeVisible();
    await page.getByRole('button', { name: '退出登录', exact: true }).click();
    await expect(second.getByRole('heading', { name: '登录你的工作空间', exact: true })).toBeVisible();
  } finally { await second.close(); }
});

test('首页双栏对齐，竖排导航和系统减弱动效可用', async ({ page }) => {
  await connect(page);
  const dock = page.getByRole('navigation', { name: '主要导航' });
  await expect(dock.getByRole('button')).toHaveCount(5);
  await expect(page.locator('.home-footer')).toHaveText('');
  const footer = page.locator('.home-footer');
  await expect(footer.getByRole('button')).toHaveCount(1);
  await expect(footer.getByRole('button', { name: '断开连接', exact: true })).toBeVisible();
  await expect(dock.getByRole('button', { name: '今日总览' })).toHaveAttribute('aria-current', 'page');
  const calendar = dock.getByRole('button', { name: '周日历' });
  const calendarLabel = calendar.getByText('周日历', { exact: true });
  await expect(calendarLabel).toBeHidden();
  await calendar.hover();
  await expect(calendarLabel).toBeVisible();
  await expect(dock.getByText('我的任务', { exact: true })).toBeHidden();
  await expect.poll(() => calendar.locator('svg').evaluate(icon => icon.getBoundingClientRect().width / Number(icon.getAttribute('width')))).toBeGreaterThan(1.2);
  const alignment = await calendar.evaluate(button => {
    const row = button.getBoundingClientRect();
    const icon = button.querySelector('svg').getBoundingClientRect();
    const label = button.querySelector('.home-dock-label').getBoundingClientRect();
    const centerX = rect => rect.x + rect.width / 2;
    const centerY = rect => rect.y + rect.height / 2;
    return { iconX: centerX(icon) - centerX(row), labelY: centerY(label) - centerY(row), labelHeight: label.height };
  });
  expect(alignment.iconX).toBeCloseTo(0);
  expect(alignment.labelY).toBeCloseTo(0);
  expect(alignment.labelHeight).toBe(38);
  await page.mouse.move(360, 50);
  await expect(calendarLabel).toBeHidden();
  const [overview, timeline, priority] = await Promise.all(
    ['.today-hero', '.daily-schedule', '.priority-panel'].map(selector => page.locator(selector).boundingBox())
  );
  expect(timeline.x).toBeCloseTo(overview.x, 0);
  expect(timeline.width).toBeCloseTo(overview.width, 0);
  expect(timeline.y).toBeGreaterThan(overview.y + overview.height);
  expect(priority.x).toBeGreaterThan(overview.x + overview.width);
  expect(priority.y).toBeCloseTo(overview.y, 0);
  expect(priority.y + priority.height).toBeCloseTo(timeline.y + timeline.height, 0);
  await expect(page.locator('.home-scene')).toHaveCSS('position', 'fixed');
  await expect(page.locator('.daily-schedule')).toHaveCSS('backdrop-filter', /blur\(/);
  const scene = page.locator('.home-scene');
  const field = scene.locator('.home-field');
  const canvas = field.locator('canvas');
  const selection = dock.locator('.home-dock-selection');
  const initialPill = await selection.elementHandle();
  const homePillTop = await selection.evaluate(element => element.getBoundingClientRect().top);
  await expect(canvas).toBeVisible();
  const frame = () => field.evaluate(element => element.paperShaderMount.getCurrentFrame());
  await expect.poll(frame).toBeGreaterThan(7400);
  const logo = page.getByRole('img', { name: '拾序 LifePilot', exact: true });
  await expect(logo).toBeVisible();
  await expect.poll(() => logo.locator('img').evaluate(image => image.naturalWidth)).toBeGreaterThan(0);
  const originalCanvas = await canvas.elementHandle();
  const homeTransform = await field.evaluate(element => getComputedStyle(element).transform);
  await dock.getByRole('button', { name: '我的任务' }).focus();
  await page.keyboard.press('Tab');
  await expect(calendar).toBeFocused();
  await expect(calendar).toHaveCSS('outline-style', 'solid');
  await expect(calendarLabel).toBeVisible();
  const dockMovement = page.waitForFunction(() => {
    const animation = document.querySelector('.home-dock-selection').getAnimations()[0];
    if (!animation) return false;
    return { duration: animation.effect.getTiming().duration, frames: animation.effect.getKeyframes().map(frame => frame.transform) };
  });
  await page.keyboard.press('Enter');
  const movement = await (await dockMovement).jsonValue();
  await expect(page.getByRole('heading', { name: '周日历', exact: true })).toBeVisible();
  await expect(page.locator('#main')).toBeFocused();
  await expect(page.locator('#main')).toHaveCSS('outline-style', 'none');
  await expect(page.getByRole('navigation', { name: '主要导航' }).getByRole('button', { name: '周日历' })).toHaveAttribute('aria-current', 'page');
  expect(await selection.evaluate((element, initial) => element === initial, initialPill)).toBe(true);
  expect(movement.duration).toBe(400);
  expect(movement.frames.length).toBeGreaterThan(3);
  await expect.poll(() => selection.evaluate(element => element.getBoundingClientRect().top)).toBeGreaterThan(homePillTop + 100);
  await expect(page.locator('.calendar-scroll')).toHaveCSS('backdrop-filter', /blur\(/);
  await expect(scene).toHaveAttribute('data-page', 'calendar');
  expect(await canvas.evaluate((element, previous) => element === previous, originalCanvas)).toBe(true);
  await expect(field).toHaveCSS('transition-duration', '0.92s');
  await expect(field).not.toHaveCSS('transform', homeTransform);
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await expect(field).toHaveCSS('transition-duration', '0s');
  const reducedFrame = await frame();
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
  expect(await frame()).toBe(reducedFrame);
  await dock.getByRole('button', { name: '今日总览', exact: true }).click();
  await expect(dock.getByRole('button', { name: '今日总览', exact: true })).toHaveAttribute('aria-current', 'page');
  expect(await selection.evaluate(element => element.getAnimations().length)).toBe(0);
  await expect.poll(() => selection.evaluate(element => element.getBoundingClientRect().top)).toBe(homePillTop);
});

test('工作台无法创建 WebGL2 时仍显示雾蓝背景，并可切换模块', async ({ page }) => {
  await page.addInitScript(() => {
    const getContext = HTMLCanvasElement.prototype.getContext;
    HTMLCanvasElement.prototype.getContext = function(type, ...options) {
      return type === 'webgl2' ? null : getContext.call(this, type, ...options);
    };
  });
  await connect(page);
  const scene = page.locator('.home-scene');
  await expect(scene).toBeVisible();
  await expect(scene.locator('canvas')).toHaveCount(0);
  await expect(scene.locator('.home-field')).toHaveCSS('background-image', /radial-gradient/);
  await page.getByRole('button', { name: '信息收集箱', exact: true }).click();
  await expect(page.getByRole('heading', { name: '信息收集箱', exact: true })).toBeVisible();
  await expect(scene).toHaveAttribute('data-page', 'inbox');
});

test('键盘切换视图、保存任务后保留可用焦点', async ({ page }) => {
  await connect(page);
  const opener = page.getByRole('button', { name: '快速新增', exact: true }).first();
  await opener.focus();
  await page.keyboard.press('Enter');
  const dialog = page.getByRole('dialog', { name: '快速新增任务', exact: true });
  await dialog.getByLabel('任务名称', { exact: true }).fill('键盘焦点验证');
  await dialog.getByRole('button', { name: '保存任务', exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await expect(opener).toBeFocused();
  await page.getByRole('button', { name: '我的任务', exact: true }).click();
  const board = page.getByRole('button', { name: '看板视图', exact: true });
  await board.focus();
  await page.keyboard.press('Enter');
  await expect(board).toHaveAttribute('aria-pressed', 'true');
  await expect(board).toBeFocused();
  const card = page.locator('.board-task').filter({ hasText: '键盘焦点验证' });
  await card.getByRole('button', { name: '完成任务', exact: true }).click();
  await expect(card.getByRole('button', { name: '恢复待办', exact: true })).toBeFocused();
});

test('弹窗保存中不可按 Esc 关闭，失败后错误可聚焦且草稿保留', async ({ page }) => {
  await connect(page);
  await page.getByRole('button', { name: '快速新增', exact: true }).first().click();
  const dialog = page.getByRole('dialog', { name: '快速新增任务', exact: true });
  await dialog.getByLabel('任务名称', { exact: true }).fill('等待中的草稿');
  let release;
  const pending = new Promise(resolve => { release = resolve; });
  await page.route('**/tasks', async route => {
    if (route.request().method() === 'POST') { await pending; await route.abort('failed'); }
    else await route.continue();
  });
  await dialog.getByRole('button', { name: '保存任务', exact: true }).click();
  await expect(dialog.getByRole('button', { name: '正在保存…', exact: true })).toBeDisabled();
  await page.keyboard.press('Escape');
  const remainsOpen = await dialog.isVisible();
  release();
  expect(remainsOpen).toBe(true);
  await expect(dialog.getByRole('alert')).toBeFocused();
  await expect(dialog.getByLabel('任务名称', { exact: true })).toHaveValue('等待中的草稿');
});

test('今日总览快速新增、标签备注、看板与完成统计', async ({ page, request }) => {
  await connect(page);
  await page.getByRole('button', { name: '快速新增', exact: true }).first().click();
  const dialog = page.getByRole('dialog', { name: '快速新增任务', exact: true });
  await dialog.getByLabel('任务名称', { exact: true }).fill('准备周末的手帐');
  await dialog.getByLabel('预计耗时（分钟）', { exact: true }).fill('25');
  await dialog.getByLabel('标签', { exact: true }).fill('生活, 整理');
  await dialog.getByLabel('备注', { exact: true }).fill('整理照片与这周的票据');
  await dialog.getByRole('button', { name: '保存任务', exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await page.getByRole('button', { name: '我的任务', exact: true }).click();
  await page.getByRole('button', { name: '看板视图', exact: true }).click();
  await page.getByLabel('筛选标签', { exact: true }).selectOption('整理');
  await expect(page.locator('[data-board-status="todo"]')).toContainText('准备周末的手帐');
  await page.getByRole('button', { name: '查看任务：准备周末的手帐', exact: true }).click();
  await expect(page.getByLabel('备注', { exact: true })).toHaveValue('整理照片与这周的票据');
  await page.getByLabel('备注', { exact: true }).fill('已经整理好照片，留出位置贴票据');
  await page.getByRole('button', { name: '保存修改', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('任务修改已保存');
  await page.getByRole('button', { name: '标记完成', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('任务状态已更新');
  await page.getByRole('button', { name: '今日总览', exact: true }).click();
  const tasks = await (await request.get('/tasks', { headers })).json();
  const created = tasks.find(t => t.title === '准备周末的手帐');
  expect(created.tags).toEqual(['生活', '整理']);
  expect(created.completed_at).toBeTruthy();
  await expect(page.locator('[data-today-completed]')).not.toHaveText('0');
  await page.screenshot({ path: '../docs/screenshots/workspace-today.png', fullPage: true });
});

test('周日历新增编辑日程、跨周导航与ICS下载', async ({ page }) => {
  await connect(page);
  await page.getByRole('button', { name: '周日历', exact: true }).click();
  await page.getByRole('button', { name: '上一周', exact: true }).click();
  await page.getByRole('button', { name: '回到本周', exact: true }).click();
  await page.getByRole('button', { name: '添加日程', exact: true }).first().click();
  const dialog = page.getByRole('dialog', { name: '添加固定日程', exact: true });
  await dialog.getByLabel('日程名称', { exact: true }).fill('周末读书时间');
  await dialog.getByRole('button', { name: '保存日程', exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await expect(page.getByRole('button', { name: '添加日程', exact: true }).first()).toBeFocused();
  await page.getByRole('button', { name: '查看日程：周末读书时间', exact: true }).click();
  const edit = page.getByRole('dialog', { name: '编辑固定日程', exact: true });
  await edit.getByLabel('日程名称', { exact: true }).fill('周末读书与整理');
  await edit.getByRole('button', { name: '保存日程', exact: true }).click();
  await expect(edit).not.toBeVisible();
  const downloadPromise = page.waitForEvent('download');
  await page.getByRole('button', { name: '导出本周日历', exact: true }).click();
  const download = await downloadPromise;
  expect(download.suggestedFilename()).toMatch(/\.ics$/);
  await page.screenshot({ path: '../docs/screenshots/workspace-calendar.png', fullPage: true });
  for (const width of [1024, 768, 390]) {
    await page.setViewportSize({ width, height: 900 });
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await expect.poll(() => page.locator('.home-dock [aria-current="page"]').evaluate(element => {
      const item = element.getBoundingClientRect(), nav = element.parentElement.getBoundingClientRect();
      return item.top >= nav.top && item.bottom <= nav.bottom;
    })).toBe(true);
    await page.screenshot({ path: `../docs/screenshots/workspace-calendar-${width}.png`, fullPage: true });
  }
});

async function enterTimelineDate(page, value) {
  await page.getByRole('button', { name: '查看日期', exact: true }).click();
  const field = page.getByRole('textbox', { name: '直接输入日期' });
  await field.fill(value);
  await field.press('Enter');
}

test('窄屏月历校验日期，支持跨月键盘选择并恢复焦点', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 640 });
  await connect(page);
  const trigger = page.getByRole('button', { name: '查看日期', exact: true });
  const picker = page.getByRole('dialog', { name: '查看日期', exact: true });
  await enterTimelineDate(page, '20440230');
  await expect(picker).toBeInViewport();
  expect(await picker.getByRole('textbox').evaluate(input => input.validity.valid)).toBe(false);
  await picker.getByRole('textbox').fill('2044-03-31');
  await picker.getByRole('button', { name: '查看', exact: true }).click();
  await expect(picker).toBeHidden();
  await expect(trigger).toBeFocused();
  await trigger.press('Enter');
  const selected = picker.locator('[data-day="2044-03-31"]');
  await expect(selected).toBeFocused();
  await selected.press('ArrowRight');
  const next = picker.locator('[data-day="2044-04-01"]');
  await expect(next).toBeFocused();
  await next.press('Enter');
  await expect(trigger).toContainText('2044/04/01');
  await trigger.click();
  await picker.getByRole('button', { name: '下个月' }).click();
  await expect(picker.getByRole('grid')).toHaveAccessibleName('2044年5月');
  await page.keyboard.press('Escape');
  await expect(trigger).toBeFocused();
  await expect(trigger).toContainText('2044/04/01');
});

test('首页的当日安排打开所选日期所在周并导出该周', async ({ page, request }) => {
  const day = '2041-03-31';
  const response = await request.post('/calendar/events', { headers, data: {
    title: '跨周日程验收', start_at: day + 'T10:00:00+08:00', end_at: day + 'T11:00:00+08:00'
  } });
  expect(response.status()).toBe(201);
  await connect(page);
  await page.setViewportSize({ width: 390, height: 844 });
  await enterTimelineDate(page, day);
  await expect(page.locator('.day-timeline')).toContainText('跨周日程验收');
  await page.locator('.overview-strip').getByRole('button', { name: /当日安排/ }).click();
  await expect(page.getByRole('heading', { name: '周日历', exact: true })).toBeVisible();
  const dayColumn = page.locator(`[data-calendar-day="${day}"]`);
  await expect(dayColumn.getByRole('button', { name: '查看日程：跨周日程验收', exact: true })).toBeInViewport();
  const downloadPromise = page.waitForEvent('download');
  await page.getByRole('button', { name: '导出本周日历', exact: true }).click();
  const download = await downloadPromise;
  expect(await readFile(await download.path(), 'utf8')).toContain('SUMMARY:跨周日程验收');
});

test('首页任务统计选择正确筛选，全局搜索从全部标签查找', async ({ page, request }) => {
  for (const { status, ...data } of [
    { title: '筛选验收已完成', status: 'done', tags: ['筛选验收标签'] },
    { title: '筛选验收延期', status: 'postponed' },
    { title: '筛选验收逾期', deadline: '2020-11-08T18:00:00+08:00' }
  ]) {
    const response = await request.post('/tasks', { headers, data });
    expect(response.status()).toBe(201);
    if (status) {
      const { id } = await response.json();
      expect((await request.patch(`/tasks/${id}`, { headers, data: { status } })).ok()).toBe(true);
    }
  }
  await connect(page);
  const overview = page.locator('.overview-strip');
  const filters = page.locator('.filters');
  const task = title => page.getByRole('button', { name: '查看任务：' + title, exact: true });
  await overview.getByRole('button', { name: /待办任务/ }).click();
  await expect(filters.getByRole('button', { name: /未完成/ })).toHaveAttribute('aria-pressed', 'true');
  await expect(task('筛选验收延期')).toBeVisible();
  await expect(task('筛选验收已完成')).toHaveCount(0);
  await page.getByRole('button', { name: '今日总览', exact: true }).click();
  await overview.getByRole('button', { name: /已经逾期/ }).click();
  await expect(filters.getByRole('button', { name: /逾期/ })).toHaveAttribute('aria-pressed', 'true');
  await expect(task('筛选验收逾期')).toBeVisible();
  await expect(task('筛选验收延期')).toHaveCount(0);
  const tags = page.getByLabel('筛选标签', { exact: true });
  const search = page.getByLabel('搜索任务', { exact: true });
  for (const open of [
    () => page.keyboard.press('Control+k'),
    () => page.getByRole('button', { name: '搜索工作空间', exact: true }).click()
  ]) {
    await tags.selectOption('筛选验收标签');
    await open();
    await expect(tags).toHaveValue('');
    await expect(search).toBeFocused();
    await search.fill('筛选验收延期');
    await expect(task('筛选验收延期')).toBeVisible();
  }
});

test('快速新增响应丢失后安全重试并保留输入', async ({ page, request }) => {
  await connect(page);
  const before = (await (await request.get('/tasks', { headers })).json()).length;
  await page.getByRole('button', { name: '快速新增', exact: true }).first().click();
  const dialog = page.getByRole('dialog', { name: '快速新增任务', exact: true });
  await dialog.getByLabel('任务名称', { exact: true }).fill('快速任务响应丢失验证');
  let drop = true;
  await page.route('**/tasks', async route => {
    if (route.request().method() === 'POST' && drop) { drop = false; await route.fetch(); await route.abort('failed'); }
    else await route.continue();
  });
  await dialog.getByRole('button', { name: '保存任务', exact: true }).click();
  await expect(dialog.getByRole('alert')).toContainText('无法连接');
  await expect(dialog.getByLabel('任务名称', { exact: true })).toHaveValue('快速任务响应丢失验证');
  await dialog.getByRole('button', { name: '保存任务', exact: true }).click();
  await expect(dialog).not.toBeVisible();
  expect((await (await request.get('/tasks', { headers })).json()).length).toBe(before + 1);
});

test('跨午夜任务按所选日期分摊时长', async ({ page, request }) => {
  await request.post('/tasks', { headers, data: { title: '跨午夜任务', duration_minutes: 180, priority: 'high', deadline: '2046-11-09T02:00:00+08:00' } });
  const plan = await (await request.post('/plans/generate', { headers, data: { start_at: '2046-11-08T23:00:00+08:00', end_at: '2046-11-09T02:00:00+08:00', buffer_minutes: 0 } })).json();
  await request.post(`/plans/${plan.id}/confirm`, { headers });
  await connect(page);
  await enterTimelineDate(page, '2046-11-08');
  await expect(page.locator('.today-hero')).toContainText('待办计划约 60 分钟');
  await expect(page.locator('.day-timeline time')).toContainText('11月9日');
  await enterTimelineDate(page, '2046-11-09');
  await expect(page.locator('.today-hero')).toContainText('待办计划约 120 分钟');
  await expect(page.locator('.day-timeline time')).toContainText('11月8日');
});

test('快速新增后立即显示计划需要更新', async ({ page, request }) => {
  const plan = await (await request.post('/plans/generate', { headers, data: { start_at: '2050-11-08T09:00:00+08:00', end_at: '2050-11-08T18:00:00+08:00', buffer_minutes: 10 } })).json();
  await request.post(`/plans/${plan.id}/confirm`, { headers });
  await connect(page);
  await expect(page.locator('.daily-schedule')).not.toContainText('计划有待更新');
  await page.getByRole('button', { name: '快速新增', exact: true }).first().click();
  const dialog = page.getByRole('dialog', { name: '快速新增任务', exact: true });
  await dialog.getByLabel('任务名称', { exact: true }).fill('让计划变化的新任务');
  await dialog.getByRole('button', { name: '保存任务', exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await expect(page.locator('.daily-schedule')).toContainText('计划有待更新');
});

test('工作台真实数据与各尺寸布局、快捷键验收', async ({ page, request }) => {
  // This server uses the disposable test database, never the personal workspace.
  for (const source of await (await request.get('/sources', { headers })).json()) await request.delete(`/sources/${source.id}`, { headers });
  for (const event of await (await request.get('/calendar/events', { headers })).json()) await request.delete(`/calendar/events/${event.id}`, { headers });
  const end = new Date(Date.now() + 3 * 3600000).toISOString();
  for (const [title, minutes, location, tags] of [['归还借来的书籍', 25, '图书馆', ['生活']], ['整理本周学习笔记', 30, '自习室', ['学习']], ['给家里打个电话', 15, '宿舍', ['家人']]]) {
    const response = await request.post('/tasks', { headers, data: { title, duration_minutes: minutes, location, tags, priority: 'high', deadline: end, notes: '留一点时间，把这件事认真做好。' } });
    expect(response.status()).toBe(201);
  }
  const completed = await (await request.post('/tasks', { headers, data: { title: '整理书桌与生活清单', tags: ['生活'] } })).json();
  await request.patch(`/tasks/${completed.id}`, { headers, data: { status: 'done' } });
  const plan = await (await request.post('/plans/generate', { headers, data: { start_at: new Date(Date.now() + 120000).toISOString(), end_at: end, buffer_minutes: 10 } })).json();
  expect((await request.post(`/plans/${plan.id}/confirm`, { headers })).status()).toBe(200);
  await connect(page);
  await expect(page.locator('.day-timeline')).toContainText('归还借来的书籍');
  for (const [width, height] of [[1440, 900], [1024, 600], [768, 1024], [390, 844]]) {
    await page.setViewportSize({ width, height });
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    const [overview, timeline, priority] = await Promise.all(
      ['.today-hero', '.daily-schedule', '.priority-panel'].map(selector => page.locator(selector).boundingBox())
    );
    if (width >= 960) {
      expect(overview.y).toBeGreaterThanOrEqual(0);
      expect(timeline.y + timeline.height).toBeLessThanOrEqual(height);
      expect(priority.y + priority.height).toBeLessThanOrEqual(height);
    } else {
      expect(priority.y).toBeGreaterThanOrEqual(timeline.y + timeline.height);
      expect(priority.width).toBeCloseTo(timeline.width, 0);
    }
    await page.screenshot({ path: `../docs/screenshots/workspace-today-${width}.png`, fullPage: true });
  }
  await page.setViewportSize({ width: 1440, height: 1000 });
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await page.locator('.priority-panel').scrollIntoViewIfNeeded();
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
  await page.screenshot({ path: '../docs/screenshots/workspace-today-glass-1440.png' });
  await page.emulateMedia({ reducedMotion: 'no-preference' });
  await page.keyboard.press('Control+k');
  await expect(page.getByRole('searchbox', { name: '搜索任务', exact: true })).toBeFocused();
  await page.getByRole('button', { name: '看板视图', exact: true }).click();
  await page.screenshot({ path: '../docs/screenshots/workspace-board.png', fullPage: true });
  await page.getByRole('button', { name: '周日历', exact: true }).click();
  await page.screenshot({ path: '../docs/screenshots/workspace-calendar.png', fullPage: true });
});
