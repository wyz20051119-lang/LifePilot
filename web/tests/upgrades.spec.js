import { test, expect } from '@playwright/test';
import { signIn } from './sign-in.js';

const headers = { 'X-API-Key': 'web-test-token' };
const tinyPng = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGNgAAIAAAUAAUevpHEAAAAASUVORK5CYII=',
  'base64'
);

test('升级全链路：截图上传、顺路连办排程、任务/资料离开拦截、路由刷新与390px可见导航', async ({ page, request }) => {
  const pageErrors = [];
  page.on('pageerror', err => pageErrors.push(err.message));

  await page.goto('/');
  await signIn(page);

  // 1. Upload screenshot in Inbox and verify preview renders on Review page
  await page.getByRole('button', { name: '信息收集箱', exact: true }).click();
  await expect(page).toHaveURL(/page=inbox/);
  await page.locator('#source-image-input').setInputFiles({
    name: 'pickup-notice.png',
    mimeType: 'image/png',
    buffer: tinyPng
  });
  await expect(page.locator('.image-attachment')).toBeVisible();
  await page.fill('#source-text', '明天下午五点前去图书馆还书，预计25分钟');
  await page.getByRole('button', { name: '提取候选任务' }).click();
  await expect(page).toHaveURL(/page=review/);
  await expect(page.locator('.source-preview-image')).toBeVisible();
  await page.getByRole('button', { name: '确认并保存' }).click();
  await expect(page.getByRole('status')).toContainText('任务已保存');

  // 2. Smart errand-chaining schedule display (图书馆 + 图书馆三楼)
  const libA = await (await request.post('/tasks', {
    headers,
    data: { title: '顺路还书A', duration_minutes: 25, deadline: '2049-05-10T10:50:00+08:00', location: '图书馆' }
  })).json();
  const libB = await (await request.post('/tasks', {
    headers,
    data: { title: '顺路借书B', duration_minutes: 25, deadline: '2049-05-10T10:50:00+08:00', location: '图书馆三楼' }
  })).json();
  await page.getByRole('button', { name: '生活计划', exact: true }).click();
  await page.getByLabel('安排开始', { exact: true }).fill('2049-05-10T10:00');
  await page.getByLabel('安排结束', { exact: true }).fill('2049-05-10T10:50');
  await page.getByLabel('缓冲分钟', { exact: true }).fill('15');
  await page.getByRole('button', { name: '生成安排方案', exact: true }).click();
  const proposal = page.locator('[data-plan-kind="proposal"]');
  await expect(proposal).toContainText('顺路连办');
  await expect(proposal).toContainText('省 15 分钟');
  await expect(proposal).toContainText('08:00–22:00');
  await page.getByRole('button', { name: '取消方案', exact: true }).click();

  // 3. Dirty-form guard on Task Detail + History API F5 reload & Back navigation
  await page.getByRole('button', { name: '我的任务', exact: true }).click();
  await page.getByRole('button', { name: `查看任务：${libA.title}` }).click();
  await expect(page).toHaveURL(new RegExp(`page=detail&task=${libA.id}`));
  await page.reload();
  await expect(page.getByRole('heading', { name: libA.title, exact: true })).toBeVisible();

  await page.fill('#task-title', '未保存的任务修改');
  await page.getByRole('button', { name: '个人中心', exact: true }).click();
  await expect(page.locator('#unsaved-dialog')).toHaveAttribute('open', '');
  await page.locator('#unsaved-dialog button[value="cancel"]').click();
  await expect(page.locator('#task-title')).toHaveValue('未保存的任务修改');
  await page.getByRole('button', { name: '个人中心', exact: true }).click();
  await page.locator('#unsaved-dialog button[value="discard"]').click();
  await expect(page).toHaveURL(/page=profile/);
  await page.goBack();
  await expect(page).toHaveURL(new RegExp(`page=detail&task=${libA.id}`));

  // 4. Touch/Narrow 390px viewport visible dock labels & zero overflow
  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole('button', { name: '今日总览', exact: true }).click();
  await expect(page.locator('.today-hero')).toBeVisible();
  const mobile = await page.evaluate(() => {
    const labels = [...document.querySelectorAll('.home-dock-label')];
    return {
      allVisible: labels.length === 5 && labels.every(el => {
        const s = getComputedStyle(el);
        const r = el.getBoundingClientRect();
        return s.visibility === 'visible' && Number(s.opacity) > 0.9 && r.width > 10 && r.height > 8;
      }),
      overflow: document.documentElement.scrollWidth > window.innerWidth
    };
  });
  expect(mobile.allVisible).toBe(true);
  expect(mobile.overflow).toBe(false);

  // Clean up test tasks so other specs stay clean
  await request.delete(`/tasks/${libA.id}`, { headers });
  await request.delete(`/tasks/${libB.id}`, { headers });
  expect(pageErrors).toEqual([]);
});
