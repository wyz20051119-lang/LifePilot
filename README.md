# 拾序 LifePilot · v0.5.0

**拾序 LifePilot** 是一款面向年轻群体与移动终端的 **AI 日常事务规划与时空排程助手**（Android / 平板原生主端 + Web 整理工作台 + FastAPI + PostgreSQL 17），核心闭环为：

> **多模态随手收集（语音 / 文字 / 截图 / 拍课表） → AI 双引擎抽取与原文证据锚定核验 → 人工确认或语义关联更新旧任务 → 固定日程与时空顺路智能排程 → 突发变动一句话重排、微步骤沉浸专注与每日效能复盘**

---

## 核心亮点（v0.5.0）

### 1. 元气赛璐璐描边视觉 × 18 项 Motion Prompt 物理动效（Android & Web 双端 100% 同步）
围绕年轻群体应有的节奏感与活力，Android 原生客户端与 Web 工作台全面同步为 **Sakuga 赛璐璐漫画描边体系**（画纸白 `#F7F6FC`、深靛墨线 `#1D1A4A`、动漫紫 `#5A4FD8`、薰衣草硬阴影 `#B8B3FF`、樱花粉高亮 `#FF5FA8` + 青春糖果砖块，完整适配深浅色模式），并在 Android（Jetpack Compose Canvas）与 Web（原生 Canvas 2D + ES Modules）**双端 100% 落地全部 18 项高互动物理动效**（保留各开源包 MIT 版权标识）：

- **Sakuga 特效核心六件套（`#1 266–271`）**：
  - `#1-266` 冲击按钮（按压预备刻度线 + 松手爆散碎片与中文拟声字 `砰！/ 唰！`）
  - `#1-267` 涂抹开关（残影拖尾 + 撞击烟雾与闪星）
  - `#1-268` 拖影滑块（快拖喷射尾烟与碎片，应用于缓冲分钟调节）
  - `#1-269` 斩击复选框（新月刀光斩击 + 液体飞溅）
  - `#1-270` 风暴进度条（进度前沿持续喷射气流速度线，满格炸开星芒）
  - `#1-271` 疾冲 Toast（斜体速线横冲入场与急刹尘烟）
- **12 项高频交互组件升级**：
  - `#1-239` **堆叠待办任务塔**：糖果色微倾任务砖块，勾选触发斩击、划线右滑退出，上方砖块按真实重力下落并弹性回弹
  - `#1-248` **悬浮变形速创菜单**：顶栏「✦ 速创」胶囊弹簧变形展开 5 项彩色快捷入口（记任务 / 加日程 / 语音记 / 突发重排 / 拍课表）
  - `#1-238` **灵动岛专注胶囊**：顶部深靛胶囊原地过冲展开，内置暂停、`+15分`、展开与完成控制
  - `#1-171 / #1-172 / #1-173` **3D 点阵思考球**：240 点斐波那契球面运转轨道（加载态）、2 倍速经线扫描球（搜索与指引态）、11 纬线声波点阵球（实时语音聆听态）
  - `#1-241` **惯性时间刻度尺**：时间字段内直接左右横滑，惯性滑行并弹簧吸附至最近 15 分钟刻度
  - `#1-225` **橡皮筋拖拽数值框**：任务耗时左右拖拽快调，超界橡皮筋阻尼拉伸与余弦回弹
  - `#1-147` **液态拖尾导航栏**：平板双悬浮侧边栏与手机底栏切换时，樱花粉胶囊沿移动轴拉长并拖出黏连液滴
  - `#2-130` **双策略决策树高亮**：排程局部调整时，S 形三层决策树实时点亮所选路径（原序稳妥 vs 全局重排）并绘出终点闭合环
  - `#1-249` **自动化步骤节点卡** & `#1-088` **无缝活力跑马灯**：收集箱与登录页注入可扇形弹出快捷动作的工作流节点卡与无缝循环标语条带

### 2. 五大系统级 AI 创新体验
1. **突发变动一句话智能重排**：自然语言输入临时加会、延期、避开时段等变动（`/copilot/disruption`），预览结构化操作清单后一键生成「保留原安排 vs 重新安排」双策略对比方案。
2. **任务 AI 微步骤拆解 & 流体云沉浸专注**：大任务一键拆分为 3–5 个低阻力微步骤（`/tasks/{id}/breakdown`），支持番茄钟专注计时、灵动岛胶囊悬浮、Android 通知栏流体云常驻进度与快捷「完成 / +15 分」操作（`/focus/sessions`）。
3. **拾序实时语音助手**：内置免弹窗实时中文声纹转写（直连系统原生语音引擎并保留系统听写回退），搭配 `#1-173` 3D 声波球与 17 柱频谱，一键切换「随口记待办」与「突发一句话调整」。
4. **拍课表 / 会议表 OCR 批量导入**：上传课表截图或粘贴文字（`/calendar/import-image` + `/calendar/events/batch`），本地中文 OCR + AI 解析并自动检测时间冲突，勾选即可批量写入周日历。
5. **每日效能复盘洞察 + 双悬浮侧边栏**：独立「复盘」洞察页展示今日完成率、专注时长与 AI 复盘建议（`/insights/daily`）；平板端采用双悬浮侧边栏（上栏 6 大核心视图：今日 / 收集箱 / 任务 / 周日历 / 计划 / 复盘；下栏 4 大 AI 快捷工具：突发 / 语音 / 专注 / 课表），信息清爽不冗杂。

### 3. 端云协同引擎与时空排程底座
- **端云协同多模态 OCR + 大模型双引擎 + 反幻觉证据锚定**：后端内置本地离线中文 OCR（`backend/app/ocr.py`：优先调用 RapidOCR / Windows 原生 WinRT 中文 OCR / Tesseract），零额外视觉 API 费用即可跑通「截图 → OCR → DeepSeek 抽取 → 原文证据锚定核验」；无网时平滑回退至确定性规则引擎。
- **语义关联与防误覆盖更新**：按场景聚类（快递寄取、图书借还、实验作业、会议讨论、医疗健康、材料办理）推荐关联任务，逐字段前后差异核对并基于 `SHA-256 revision` 防止跨端覆盖。
- **时空约束 + 场馆时段 + 顺路连办排程（`smart-spatiotemporal-v2`）**：自动避开固定日程与夜间作息（`23:00–08:00`），内置常见校园/生活场馆开放时段；同地点相邻任务自动顺路连办并量化标出节省缓冲分钟数。
- **跨端协同与系统集成**：支持 Android 系统分享接收文本/截图（`ACTION_SEND`）、App Shortcuts 快捷入口、桌面今日小组件、ICS 日历导出，以及 Web 端全套快捷键与 History API 路由。

---

## 当前电脑快速运行

### 1. 配置本地环境变量

复制 [.env.example](.env.example) 为根目录 `.env`（已被 `.gitignore` 忽略，**切勿提交或打包进分享包**），填入本地数据库密码、随机 `API_TOKEN`（至少 6 位）；如需开启大模型抽取，取消注释并配置：

```env
LLM_BASE_URL=https://api.deepseek.com/v1
LLM_API_KEY=你的密钥
LLM_MODEL=deepseek-chat
# 可选：若主模型仅支持文本，可单独配置截图识别视觉模型
# LLM_VISION_BASE_URL=
# LLM_VISION_API_KEY=
# LLM_VISION_MODEL=
```

局域网真机联调时可在 `.env` 中设置 `HOST=0.0.0.0` 与 `PORT=8000`。

### 2. 启动后端与 Web 工作台

```powershell
.\dev.ps1 start
```

打开浏览器访问 `http://127.0.0.1:8000/`。首次使用点击「首次设置账号」，输入 `.env` 中的 `API_TOKEN` 完成本机账号初始化，后续用账号密码登录；也可访问 `/docs` 查看 OpenAPI 文档。停止数据库运行 `.\dev.ps1 stop`。

### 3. 运行自动化测试

```powershell
# 后端全量测试（62 项，自动使用独立的 *_test 测试数据库并隔离 .env 中的大模型密钥）
.\dev.ps1 test

# Web 浏览器端到端测试（使用独立测试库与本机 Chrome）
cd web
npm ci
npm test
```

### 4. 构建与安装 Android APK

```powershell
.\dev.ps1 build
# 连接已开启 USB 调试的 Android 8.0+ 真机或平板后：
.\dev.ps1 device
```

产物位于：
- Debug APK：`android\app\build\outputs\apk\debug\app-debug.apk`
- Release APK：`android\app\build\outputs\apk\release\app-release-unsigned.apk`

真机不连 USB 线时，在 App 登录页点击「服务器连接设置」，填入电脑局域网地址（如 `http://192.168.x.x:8000`，Release 包需 HTTPS）验证连通后即可独立登录。详细协作步骤见 [组员启动指南.md](组员启动指南.md)。

---

## 工程结构与核心文档

- `backend/app/`：FastAPI 核心服务
  - `main.py`：来源（含截图）、候选确认、任务更新、专注记录、复盘洞察与静态托管
  - `copilot.py`：突发重排解析、AI 微步骤拆解、拍课表批量解析与每日效能复盘
  - `llm_extractor.py`：OpenAI 兼容多模态抽取与反幻觉原文证据核验层
  - `ocr.py` / `parser.py`：本地离线中文 OCR 与确定性中文规则回退引擎
  - `review.py`：语义场景关联匹配与关键核对问题排序
  - `scheduling.py` / `planning.py`：`smart-spatiotemporal-v2` 时空约束、场馆时段与顺路连办排程引擎
  - `account.py` / `database.py` / `icalendar.py`：本机账号会话认证、PostgreSQL 连接与 ICS 日历导出
- `android/app/src/main/java/cn/shixu/lifepilot/`：Kotlin 2.1 + Jetpack Compose Material 3 原生客户端
  - `SakugaVfxEngine.kt` / `SakugaControls.kt` / `SakugaMotionComponents.kt`：赛璐璐特效引擎与 18 项 Motion Prompt 交互组件
  - `VoiceStudioDialog.kt` / `CopilotDialogsAndWidgets.kt` / `FocusLiveNotification.kt`：实时语音助手、AI 协同弹窗、灵动岛与流体云通知
  - `WorkspaceScreens.kt` / `PlanningScreen.kt` / `MainActivity.kt` / `AuthAndProfileScreens.kt`：核心工作台视图与双悬浮侧边栏
- `web/public/`：原生 ES Modules + CSS + WebGL Shaders 整理工作台（无前端构建依赖）
- 文档索引：[PRODUCT.md](PRODUCT.md) · [DESIGN.md](DESIGN.md) · [docs/api.md](docs/api.md) · [docs/files.md](docs/files.md) · [docs/status.md](docs/status.md)

## 环境复现说明

需 Python 3.12、JDK 17/21、Android SDK API 35（build-tools 35.0.0）、Gradle 8.11.1、PostgreSQL 17（AGP 8.9.2 / Kotlin 2.1.20 / Compose BOM 2025.04.01）。`.tools`、`.venv`、`.env`、`android/local.properties` 均属于本地环境文件，不属于源代码交付范围。
