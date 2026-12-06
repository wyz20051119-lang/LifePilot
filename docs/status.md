# 当前项目状态 · LifePilot 0.4.0 · 2026-12-05

## 最新交付总览

已完成三大核心里程碑并全部通过自动化回归验证：

1. **Android 主端全面升级至 v0.4.0（与 Web 完整对齐）**：
   - 视觉体系全面统一为冷感纸白 `#F2F4F6`、雾蓝 `#3E5A78` 与深色模式，采用五栏底部 `NavigationBar`（今日、收集箱、任务、周日历、计划）。
   - 支持应用内服务器地址配置、`/health` 连通测试与 Cookie 会话登录/首次初始化，摆脱 USB `adb reverse` 绑定；后端支持 `HOST` / `PORT` 环境变量监听局域网。
   - 补齐原生 Material 3 `DatePickerDialog` + `TimePicker`、今日时间线与跨午夜分摊统计、周日历与 ICS 导出、快速新增、标签与备注、列表/看板双视图、新消息关联更新旧任务（字段差异预览与 409 版本冲突恢复）、未保存离开拦截与局部重排策略对比。

2. **多模态大模型抽取 + 反幻觉证据锚定 + 时空顺路智能排程**：
   - 新增 `backend/app/llm_extractor.py`，支持 OpenAI 兼容协议（已实测跑通 DeepSeek 官方接口 `deepseek-chat`，并支持文本模型与视觉识图模型独立配置），内置原文证据锚定核验与时间/耗时合法性防幻觉拦截；未配置或网络异常时自动回退至升级后的离线确定性规则引擎 `parser.py`。
   - `review.py` 升级为语义场景聚类 + 同地点关联匹配，支持同义词/换说法的消息关联。
   - `scheduling.py` 升级为 `smart-spatiotemporal-v2`，支持夜间作息避让（`23:00–08:00`，可开关）、常见校园/生活场馆开放时段约束与同地点顺路连办缓冲豁免（量化展示节省分钟数）。
   - Web 与 Android 双端补齐截图上传 / `Ctrl+V` 贴图 / `ACTION_SEND image/*` 分享导入、置信度与证据核对徽标、以及顺路连办与场馆开放时段展示。

3. **文档视觉一致性统一与 Web 走查遗留项闭环**：
   - 全面统一 `DESIGN.md`、`PRODUCT.md`、`README.md`、`docs/api.md`、`docs/status.md` 与 `index.html` 的冷感纸白 + 雾蓝视觉体系及能力说明，清理历史“暖白＋森林绿 / 暂缓移动端 / 未接入大模型”等矛盾描述。
   - 补齐 Web 用户走查遗留项：任务详情与个人中心未保存编辑离开拦截（F1）、`History API` URL 路由与刷新/前进后退恢复（F6）、触屏/窄屏顶部五栏可见标签导航（F7）以及动态 `theme-color`。

## 最新验证证据

| 验证项 | 结果 | 说明 |
| --- | --- | --- |
| 后端全量测试（PostgreSQL 17） | **54 passed**（`0 failed`） | 原有 48 项零回归 + 新增多模态/反幻觉/降级/语义关联/作息场馆/顺路连办 6 项测试全绿；测试 fixture 自动隔离 `.env` 大模型密钥 |
| DeepSeek 在线真实联调 | **通过** | 实测复杂中文多任务提取，精确计算“下周三下午五点一刻前”且对“有空/顺便”诚实留空，`evidence_grounded=true` |
| Android 单元测试 + APK 构建 | **BUILD SUCCESSFUL** | `testDebugUnitTest` 全部通过，115 tasks 执行完成，零 `aapt2` 警告，产出 Debug APK（9.44 MB）与 Release APK（6.87 MB） |
| Web 前端语法检查 | **通过（Exit 0）** | `node --check` 校验 `web/public/app.js` 与 `workspace-motion.js` 零错误 |

## 当前已知边界

- DeepSeek 官方 `deepseek-chat` 为纯文本模型；若需开启截图自动识图，在 `.env` 中补充独立视觉模型配置（`LLM_VISION_BASE_URL` / `LLM_VISION_API_KEY` / `LLM_VISION_MODEL`）即可无缝生效。
- 排程缓冲时间由用户设置（同地点连办自动豁免往返缓冲），尚未接入第三方地图实时路况 API、后台系统闹钟推送或与第三方日历的双向同步。
- 当前为单工作空间本机/自托管账号体系，尚未包含多租户隔离与历史更新一键回滚功能。
