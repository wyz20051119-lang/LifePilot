import { expect } from '@playwright/test';

export async function signIn(page) {
  await page.getByLabel('账号', { exact: true }).fill('web-owner');
  await page.getByLabel('密码', { exact: true }).fill('web-test-password');
  await page.getByRole('button', { name: '登录工作空间', exact: true }).click();
  await expect(page.getByRole('heading', { name: '今天的安排', exact: true })).toBeVisible();
  await expect(page.locator('html')).not.toHaveClass(/access-handoff/);
}
