# 拾序 LifePilot · 0.4.0

**拾序 LifePilot** 是一款面向移动终端与桌面整理协同的生活事务规划助手（Android 原生主端 + Web 整理工作台 + FastAPI + PostgreSQL 17），核心闭环为：

> **主动收集（文字 / 截图） → AI 双引擎抽取与原文证据锚定核验 → 人工确认或语义关联更新旧任务 → 固定日程与时空顺路智能排程 → 局部调整策略对比与确认**

---

## 核心特性（v0.4.0）

- **双端视觉与能力全面对齐**：Web 与 Android 统一采用**冷感纸白 `#F2F4F6`、科技碳黑 `#101216` 与雾蓝 `#496481`**（支持深色模式切换）；均完整覆盖「今日总览、信息收集箱、我的任务（列表/看板）、周日历（含 ICS 导出）、生活计划、个人中心」。
- **Android 独立连接与原生体验**：支持在 App 内直接配置局域网 IP 或云服务器 HTTPS 地址、在线连通性检测与账号密码会话登录；全套原生 Material 3 `DatePickerDialog` + `TimePicker`；支持从微信/相册通过系统分享向拾序发送纯文本或截图（`ACTION_SEND` `text/plain` 与 `image/*`）。
- **端云协同多模态 OCR + 大模型双引擎 + 反幻觉证据锚定**：
  - 后端内置**本地离线中文 OCR 引擎**（`backend/app/ocr.py`：自动优先调用 RapidOCR / Windows 原生 WinRT 中文 OCR / Tesseract，附带中文字符间距与取件码连字符清洗），实现**零额外视觉 API 费用**的「截图 → 本地中文 OCR 识别 → DeepSeek 结构化抽取 → 原文证据锚定核验」全自动闭环（无网时亦支持本地 OCR → 确定性规则引擎提取）。
  - 同时支持标准 OpenAI 兼容协议（已实测跑通 DeepSeek 官方接口 `deepseek-chat`，并支持独立视觉多模态模型 `LLM_VISION_MODEL`）；每次抽取均经过原文证据锚定、时区合法性与边界反幻觉校验，并在审核页同屏展示原始截图与 OCR 识别原文。
- **语义关联与防误覆盖更新**：新消息支持按语义场景聚类（快递寄取、图书借还、实验作业、会议讨论、医疗健康、材料办理）推荐关联任务；选择更新旧任务时展示逐字段前后差异，并基于 `SHA-256 revision` 防止跨端覆盖。
- **时空约束 + 场馆时段 + 顺路连办排程（`smart-spatiotemporal-v2`）**：
  - 自动避开固定日程与夜间作息（`23:00–08:00`，支持开关），内置图书馆、快递驿站、教务处、校医院、食堂、打印店、体育馆等常见开放时段约束。
  - 同地点/同区域连续任务自动启用**顺路连办**，豁免往返缓冲时间并在方案指标与日程卡片中明确标出节省分钟数；局部调整同时给出「保留原安排」与「重新安排」量化对比。
- **Web 端完整交互打磨**：支持快捷键（`N` 快速新增、`Ctrl/Cmd + K` 全局搜索）、`Ctrl+V` 剪贴板贴图、`History API` URL 路由（刷新保持当前页与浏览器前进/后退）、未保存编辑离开拦截保护，以及触屏窄屏可见文字标签导航。

---

## 当前电脑快速运行

### 1. 配置本地环境变量

复制 [.env.example](.env.example) 为根目录 `.env`（已被 `.gitignore` 忽略，**切勿提交或打包进分享包**），填入本地数据库密码、随机 `API_TOKEN`（至少 6 位），如需开启大模型抽取，取消注释并配置：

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
# 后端全量测试（54 项，自动使用独立的 *_test 测试数据库并隔离 .env 中的大模型密钥）
.\dev.ps1 test

# Web 浏览器端到端测试（使用独立测试库与本机 Chrome）
cd web
npm ci
npm test
```

### 4. 构建与安装 Android APK

```powershell
.\dev.ps1 build
# 连接已开启 USB 调试的 Android 8.0+ 真机或模拟器后：
.\dev.ps1 device
```

产物位于：
- Debug APK：`android\app\build\outputs\apk\debug\app-debug.apk`
- Release APK：`android\app\build\outputs\apk\release\app-release-unsigned.apk`

真机不连 USB 线时，在手机 App 登录页点击「服务器地址设置」，填入电脑局域网地址（如 `http://192.168.x.x:8000`，Release 包需 HTTPS）验证连通后即可使用账号密码独立登录。详细协作步骤见 [组员启动指南.md](组员启动指南.md)。

---

## 工程结构与核心文档

- `backend/app/`：FastAPI 核心服务
  - `main.py`：来源（含截图）、候选确认、任务更新与静态托管
  - `llm_extractor.py`：OpenAI 兼容多模态抽取与反幻觉原文证据核验层
  - `parser.py`：离线确定性中文解析回退引擎
  - `review.py`：语义场景关联匹配与关键核对问题排序
  - `scheduling.py` / `planning.py`：`smart-spatiotemporal-v2` 时空约束、场馆时段与顺路连办排程引擎
  - `account.py` / `database.py` / `icalendar.py`：本机账号会话认证、PostgreSQL 连接与 ICS 日历导出
- `web/public/`：原生 ES Modules + CSS + WebGL Shaders 整理工作台（无前端构建依赖）
- `android/`：Kotlin 2.1 + Jetpack Compose Material 3 原生客户端
- 文档索引：[PRODUCT.md](PRODUCT.md) · [DESIGN.md](DESIGN.md) · [docs/api.md](docs/api.md) · [docs/status.md](docs/status.md) · [docs/web-user-audit.md](docs/web-user-audit.md)

## 环境复现说明

需 Python 3.12、JDK 17/21、Android SDK API 35（build-tools 35.0.0）、Gradle 8.11.1、PostgreSQL 17（AGP 8.9.2 / Kotlin 2.1.20 / Compose BOM 2025.04.01）。`.tools`、`.venv`、`.env`、`android/local.properties` 均属于本地环境文件，不属于源代码交付范围。
