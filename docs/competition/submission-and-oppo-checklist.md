# 拾序 LifePilot · 竞赛自研边界声明与 OPPO 上架准备清单

> 面向第二十届全国大学生软件创新大赛（赛题 2：AI 融入日常——面向移动终端的系统级智能体验创新），供作品设计文档、复赛 AI 辅助代码评估核验及 OPPO 软件商店上架参考。

---

## 一、自研核心模块与开源依赖边界清册

### 1. 团队自研核心模块（核心创新与工程主体）

| 模块 | 源码位置 | 核心创新与工程价值 |
| --- | --- | --- |
| **端云协同本地 OCR + 大模型抽取 + 反幻觉证据锚定** | `backend/app/ocr.py`、`backend/app/win_ocr.ps1`、`backend/app/llm_extractor.py`、`backend/app/parser.py` | 内置零额外成本的本地中文 OCR（RapidOCR / Windows 原生 WinRT OCR / Tesseract）与中文间距/取件码清洗，打通「截图 → 本地 OCR 识图 → DeepSeek 结构化抽取 → 原文证据锚定核验」闭环；同时兼容独立视觉模型，断网自动回退本地 OCR + 确定性规则引擎。 |
| **语义场景关联与防误覆盖更新机制** | `backend/app/review.py`、`backend/app/main.py` | 基于生活场景语义聚类（快递寄取、图书借还、实验作业、会议讨论、医疗健康、材料办理）与地点匹配识别关联旧任务；按字段差异预览、基于 `SHA-256 revision` 乐观锁防并发覆盖，并保留独立 `task_updates` 变更审计历史。 |
| **时空约束 + 场馆时段 + 顺路连办排程器（`smart-spatiotemporal-v2`）** | `backend/app/scheduling.py`、`backend/app/planning.py` | 纯自研确定性多策略约束优化求解器：自动避开固定日程与夜间作息（`23:00–08:00`），内置校园/生活场馆开放时段规则，对同地点/同区域连续任务豁免往返缓冲实现**顺路连办**，并在局部重排时提供「保留原安排 / 智能重排」的量化取舍对比（已排/未排/移动项/移动分钟/顺路省时）。 |
| **Android 原生主端 + 系统级日常触达入口（v0.4.0）** | `android/app/src/main/java/cn/shixu/lifepilot/`、`android/app/src/main/res/` | 完整对齐 0.4 工作台能力；支持应用内动态服务器地址配置与 Cookie 会话登录；实现全局划词直达（`ACTION_PROCESS_TEXT`「用拾序整理」）、文本/截图系统分享（`ACTION_SEND`）、桌面长按快捷方式（App Shortcuts）、原生桌面微件（`TodayWidgetProvider`）、系统原生历法写入（`CalendarContract` Intent）与行程摘要分享。 |
| **Web 液态玻璃整理工作台与防丢保护** | `web/public/app.js`、`workspace.js`、`home.css`、`styles.css` | 零前端构建依赖的原生 ES Modules 工作台，支持截图上传与 `Ctrl+V` 贴图、`History API` URL 路由与刷新保持、未保存表单离开拦截（Dirty-Form Guard）与触屏窄屏五栏可见标签导航。 |

### 2. 第三方开源框架与可视化素材声明（明确复用边界）

| 类别 | 名称与版本 | 许可证 | 用途说明 |
| --- | --- | --- | --- |
| 后端框架 | FastAPI `0.162.2`、Uvicorn `0.54.0`、Pydantic `2.14.3`、httpx `0.28.1`、psycopg `3.3.8` | MIT / BSD / LGPL-3.0 | Web API 路由、输入校验、HTTP 客户端与 PostgreSQL 驱动 |
| 数据库 | PostgreSQL `17.6` | PostgreSQL License | 唯一持久化存储与事务并发锁 |
| Android 框架 | Kotlin `2.1.20`、AndroidX Compose BOM `2025.04.01`、Material 3、JUnit `4.13.2` | Apache 2.0 / EPL | 原生 Android UI、原生日期时间选择器与单元测试 |
| Web 视觉参考 | Paper Shaders Mesh Gradient、ThreeUI Fluid Field、Uiverse Wave Loader（保留源码归属说明与 `web/public/` 许可说明） | MIT | 登录页流体背景与工作台雾蓝光影画布（附 Canvas 2D 与减弱动效降级） |

---

## 二、已实测验证指标汇总

| 验证维度 | 覆盖范围 | 实测结果 |
| --- | --- | --- |
| **后端全量集成测试**（PostgreSQL 17） | 账号认证、幂等创建、多模态截图存储、反幻觉证据锚定与回退、语义关联与并发更新、时空作息/场馆/顺路连办排程、ICS 导出 | **54 passed / 0 failed** |
| **真实大模型在线抽取联调** | DeepSeek 官方接口 `https://api.deepseek.com/v1`（`deepseek-chat`）复杂多事项中文提取 + 严格校历计算 + 模糊时间不猜 | **通过**（精准识别下周三五点一刻、`evidence_grounded=true`） |
| **Web 端无头 Chrome 端到端测试** | 登录、F1 未保存离开拦截、F6 `History API` 刷新/后退恢复、F7 390px 触屏五栏标签可见与零横向溢出、深浅色 `theme-color` | **6/6 全通过** |
| **Android 单元测试与双版本 APK 构建** | 服务器地址校验、Cookie 解析、跨午夜时长分摊、任务状态/标签校验、分享摘要生成；Debug + Release APK 打包 | **7 unit tests passed · BUILD SUCCESSFUL（0 aapt2 警告）** |

---

## 三、OPPO 开放平台与软件商店上架准备清单

1. **隐私与权限合规（最小权限优势）**
   - `AndroidManifest.xml` 仅申请 **`android.permission.INTERNET`** 一项权限。
   - 划词整理、文字/截图分享、写入系统日历（`CalendarContract.Events` `ACTION_INSERT`）与分享摘要均采用 Android 系统原生 Intent 交由用户主动触发确认，**不申请无障碍、悬浮窗、读取通知栏、读写通讯录或后台定位等任何高敏权限**，极易通过 OPPO 软件商店隐私合规机审。
2. **Release 安全加固**
   - Release 包已强制关闭明文 HTTP（仅允许 `https://` 后端地址），不内嵌任何 `API_TOKEN` 或大模型密钥，并在退出登录时自动清空会话 Cookie 与桌面微件缓存。
3. **上架前仅需补齐的 3 项发布资料**
   - 在 [OPPO 开放平台](https://open.oppomobile.com) 完成个人开发者实名认证，并按赛程通知将开发者 ID 与应用名登记至组委会表格。
   - 生成正式签名密钥库（`keytool -genkeypair ...`，切勿提交仓库），在 `android/app/build.gradle.kts` 配置 `signingConfigs.release` 后构建签名版 Release APK。
   - 准备隐私政策说明页（说明仅在用户主动提交时将文字/截图发送至所配置后端服务，可随时删除来源与任务）及 5 张真机应用截图（今日总览、收集箱划词/截图识别、候选证据核对、智能顺路生活计划、桌面微件）。

---

## 四、竞赛提交前脱敏打包命令

在仓库根目录执行：

```powershell
python scripts/package_contest.py
```

脚本会自动排除 `.env`、`local.properties`、`.venv`、`.tools`、`build/`、`node_modules/`、`__pycache__/` 与 `dev.ps1`，并对全部拟打包源码执行密钥泄露扫描（发现 `sk-...` 等密钥立即拦截终止），校验通过后在 `dist/` 下生成标准交赛压缩包 `LifePilot-Contest-Submission-<日期>.zip`。
