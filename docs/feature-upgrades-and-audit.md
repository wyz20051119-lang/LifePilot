# 拾序 LifePilot — 功能升级、智能优化与代码体检总览

> 记录分支：`feat/map-planning`  
> 最近更新：2026-12-14  
> 测试状态：后端 `76 passed`（`backend/manage.py test`），前端全部 `.js` 文件 `node --check` 语法通过。

---

## 一、高德地图规划、实时定位与多任务最优路线

### 1. 核心能力
- **高德地图 JS API 2.0 集成**：支持点位编号标记、步行 / 骑行 / 公交地铁 / 驾车四种真实路网路线规划、距离与预计耗时统计、以及地理编码数据库缓存（`location_cache`）。
- **实时当前位置显示与手动校准**：
  - 自动调用 `AMap.Geolocation` + 浏览器 GPS，在地图渲染带呼吸光圈的蓝色当前位置点，并逆地理编码获取当前城市与区县。
  - 支持 **「📌 点图设起点」**（地图任意点击落点）以及 **起点搜索框** 输入校内楼栋/地标精确校准，持久化至 `localStorage`。
- **分级周边精准搜索（防跨省/防乱跳）**：
  - 统一基准优先级（`getEffectiveCenter`）：**手动校准起点 > 锁定的学校/城市范围锚点 > 电脑自动 IP 定位**，避免台式机/校园网 IP 漂移至外省（如北京）导致搜索与地图视野跳动。
  - 并发执行 **5km 校内/周边检索 + 30km 城区检索 + 同城 `PlaceSearch` + 同城 `AutoComplete`**，自动去除括号分词干扰（如 `中国石油大学(华东)`），按 **5km → 50km 同城 → 同城联想 → 兜底** 分级并严格按本地 Haversine 球面距离由近到远排序。
  - 一次展示最多 **16 条**候选，每条显示精确名称、分类标签、蓝色距离胶囊与完整详细地址；支持点击下拉顶部按钮一键触发定位。
- **多任务最高效率自动路线规划**：
  - 支持自由勾选/全选当日任务，后端接口 `POST /map/optimize-route` 综合考量 **起点距离 + 路网通行耗时 + 任务截止时间（DDL）+ 场馆开放时间窗 + 优先级**。
  - 求解策略：≤ 7 站使用全排列精确求全局最优；> 7 站采用多起点贪心 + 2-opt / Or-opt 局部搜索，返回最优顺序、各站 ETA、准时/超时风险标识及节省的距离与时间。
  - 支持 **「✓ 一键同步到今日计划」**（`POST /map/apply-route-plan`），直接写入当日确认计划并完整保留其他日期的已有排程。

### 2. 相关文件与接口
- 后端：[backend/app/map_planning.py](../backend/app/map_planning.py)
  - `GET /map/config` — 返回高德地图前端配置与支持模式
  - `GET /map/day-stops` — 聚合当日排程与带地点待办及缓存坐标
  - `PUT /map/geocode-cache` — 写入/更新地点坐标缓存
  - `POST /map/optimize-route` — 多任务综合效率最优路线求解
  - `POST /map/apply-route-plan` — 将最优顺路顺序同步到当日确认计划
- 前端：[web/public/map-planning.js](../web/public/map-planning.js)、[web/public/map-planning.css](../web/public/map-planning.css)、[web/public/app.js](../web/public/app.js)
- 测试：[backend/tests/test_map_planning.py](../backend/tests/test_map_planning.py)

---

## 二、课表 OCR 与文件精准导入（5 项全面升级）

### 1. 五大优化方案
1. **方案 A — 视觉多模态大模型直读**：配置 `LLM_VISION_MODEL`（兼容 OpenAI Vision 接口）后，直接将课表图片送入视觉模型，结合学校作息表与目标周次一步产出结构化课程。
2. **方案 B — 本地 RapidOCR + 2D 网格坐标重构**：
   - 默认离线引擎升级为 `RapidOCR`（`rapidocr-onnxruntime==1.4.4`），保留每个文字块的 `(x_min, y_min, x_max, y_max)` 坐标。
   - 自动识别表头星期列与左侧节次轴，按二维空间聚类合并同一单元格的多行文字（课程名 + 教室 + 周次），并支持单双周与周次范围（如 `1-16单周`、`3,5,7周`）精准过滤。
3. **方案 C — 学校作息预设 + 导入前可视化编辑**：
   - 内置 **标准 08:00 / 中国石油大学（华东）08:20 / 08:30** 三套高校作息表，支持自定义 1–12 节起止时间并持久化至本地。
   - 导入前提供可视化编辑表，支持逐行修改课程名称与起止时间、勾选/删除、**「+ 手动补加」**以及展开查看原始 OCR 文本。
4. **方案 D — `.ics` / `.csv` / `.wakeup_schedule` 100% 精准文件导入**：
   - 新增 `POST /calendar/import-file` 与前端「导入文件」标签页，支持 UTF-8 / GB18030 自动解码、RFC 5545 折行展开与 `RRULE:FREQ=WEEKLY` 周期课表映射、中文 CSV 列匹配及 WakeUp 课程表 5 行 JSON 格式解析。
5. **方案 E — 图像高清预处理增强**：
   - 基于 `Pillow==13.0.0` 在识别前自动执行 EXIF 方向纠偏、RGB 转换、LANCZOS 超分放大（低分辨率截图自动放大至宽度 ≥ 1500px）、对比度（1.22x）与锐度（1.35x）增强。

### 2. 高校教务系统接入建议（4 种方案）
1. **借道 WakeUp / 教务导出文件（现已可用）**：用 WakeUp 拉取教务课表后导出 `.ics` / `.wakeup_schedule`，直接拖入 LifePilot 实现 100% 精准导入。
2. **浏览器一键同步脚本（油猴 / 书签工具，最推荐深度接入）**：用户在浏览器自行过统一认证与验证码，在教务课表页一键读取页面 DOM/JSON 推送至本地 LifePilot API，后端零密码风险。
3. **教务网页 `Ctrl+S` 保存 `.html` 上传解析**：直接解析正方 / 强智 / 通用 `<table>` 课表，免装插件且零 OCR 误差。
4. **官方 OAuth / 模拟登录**：若学校信息办提供官方 API 可对接；模拟登录因验证码与账号安全风险一般不推荐。

### 3. 相关文件与接口
- 后端：[backend/app/ocr.py](../backend/app/ocr.py)、[backend/app/timetable.py](../backend/app/timetable.py)、[backend/app/copilot.py](../backend/app/copilot.py)
  - `GET /calendar/bell-presets` — 获取学校作息节次预设与当前 OCR/视觉能力
  - `POST /calendar/import-image` — 4 级流水线（Vision VLM → RapidOCR 2D 网格 → Text LLM + 网格 → 规则兜底）
  - `POST /calendar/import-file` — `.ics` / `.csv` / `.wakeup_schedule` 文件精准解析
- 前端：[web/public/sakuga-copilot.js](../web/public/sakuga-copilot.js)、[web/public/sakuga-theme.css](../web/public/sakuga-theme.css)
- 依赖：[backend/requirements.txt](../backend/requirements.txt)（新增 `Pillow==13.0.0`、`rapidocr-onnxruntime==1.4.4`）
- 测试：[backend/tests/test_timetable.py](../backend/tests/test_timetable.py)

---

## 三、智能化、易操作与创意交互升级

### 1. 全局智能速达指令面板（`Ctrl+K` / 右下角 `✦ 智能速达`）
- **文件**：[web/public/command-palette.js](../web/public/command-palette.js)、[web/public/sakuga-theme.css](../web/public/sakuga-theme.css)、[web/public/app.js](../web/public/app.js)
- **功能**：
  - 任意页面按 `Ctrl+K`（Mac 为 `⌘K`）或点击右下角悬浮胶囊呼出，全程支持 `↑↓ / Enter / Esc` 键盘操作。
  - 支持一键跳转全部页面、呼出所有 AI 工具（拍课表、地图规划、突发重排、语音速记、复盘洞察、主题切换）。
  - 实时模糊搜索全部未完成待办，列表行右侧直接提供 **`专注`** 与 **`定位`** 快捷按钮。
  - 输入任意自然语言时，顶部自动出现 **`✨ 让小序 AI 执行`** 与 **`➕ 极速新建任务`** 两个直达操作。

### 2. 「✦ 此刻智能决策（Smart Next-Action Advisor）」
- **接口**：`GET /copilot/next-action`（[backend/app/copilot.py](../backend/app/copilot.py)）
- **算法**：实时检测距离下一场固定日程/课程还剩多少分钟空档，综合 **截止紧迫度（逾期/6h/24h）+ 优先级 + 空档时长匹配度** 评分排序，推荐当下最值得立刻开干的任务及最佳专注时长，并在 `Ctrl+K` 面板与小序 AI 芯片中支持一键 **`🚀 专注`** 或 **`📍 定位`**。

### 3. 小序 AI 本地语义解析升级
- **文件**：[backend/app/assistant.py](../backend/app/assistant.py)
- 本地兜底模式新建任务自动接入 `parser.extract`，提取地点、截止时间、预计耗时与优先级；新增「此刻最该做什么」「打开地图规划」「突发变动重排」「拍课表导入」等意图直达。
- 测试：[backend/tests/test_smart_copilot.py](../backend/tests/test_smart_copilot.py)

---

## 四、代码质量体检与 Bug 修复清单

| # | 位置 | 发现的问题 | 修复措施 |
|---|------|------------|----------|
| 1 | [sakuga-copilot.js](../web/public/sakuga-copilot.js) | 每日效能复盘弹窗读取了旧字段名 `completed_tasks_7d` / `focus_minutes_7d` / `morning_brief`，导致数据始终显示 `0 / 0 / 0` | 对齐后端真实返回字段 `completed_7d` / `total_focus_minutes` / `saved_buffer_minutes` / `daily_brief` |
| 2 | [assistant.py](../backend/app/assistant.py) | 本地模式点击默认快捷指令「总结今日待办与重点」误触发新建任务，产生垃圾任务 | 重排意图匹配优先级，总结/复盘/地图/突发均优先于新建任务，并读取真实统计字段 |
| 3 | [sakuga-assistant.js](../web/public/sakuga-assistant.js) | `isOpen = aiState.expanded \|\| hasHistory \|\| aiState.busy` 导致有聊天记录时「收起对话」按钮完全无效 | 改为 `isOpen = aiState.expanded \|\| aiState.busy`，初始展开态由历史记录决定 |
| 4 | [sakuga-copilot.js](../web/public/sakuga-copilot.js) & [sakuga-assistant.js](../web/public/sakuga-assistant.js) | `SpeechRecognition` 临时转写结果与最终结果叠加导致出现重复字（如「你好」变成「你你好」） | 分离 `baseDraft`、`finalPart`、`interimPart` 干净拼接 |
| 5 | [map-planning.js](../web/public/map-planning.js) | 地图 SDK 加载时 `AMap.plugin` 任一子插件慢会拖到 15 秒超时报错 | 增加 5 秒非阻塞插件保护、脚本自动重试 1 次及「🔄 重新加载地图」按钮 |
| 6 | [main.py](../backend/app/main.py) & [map-planning.js](../web/public/map-planning.js) | CSP `connect-src` 缺少 `blob: data:` 且跨省偏移点位把 `setFitView` 缩到全国层级导致详细地图消失 | 补全 CSP `blob: data:`、显式开启 `bg/road/building/point` 全要素图层、屏蔽跨省偏移点位拉远视野 |
| 7 | [map-planning.js](../web/public/map-planning.js) | 搜索时把学校名误传给高德 `city` 参数，且依赖 `AMap.GeometryUtil` 导致距离排序失效或搜出外省结果 | 增加合法城市名校验、逆地理编码补全真实城市、纯 JS Haversine 测距与分级距离排序 |
| 8 | [assistant.py](../backend/app/assistant.py) | `open_workspace_view` 缺少 `map` 视图映射 | 补齐 `'map': '地图规划'` 路由支持 |

---

## 五、本地运行与验证方式

### 1. 环境变量模板（项目根目录 `.env`，请勿提交真实密钥）
```env
DATABASE_URL=postgresql://lifepilot:<password>@127.0.0.1:55432/lifepilot
TEST_DATABASE_URL=postgresql://lifepilot:<password>@127.0.0.1:55432/lifepilot_test
API_TOKEN=<your_local_api_token>
AMAP_KEY=<your_amap_web_js_key>
AMAP_SECURITY_JS_CODE=<your_amap_security_js_code>
# 可选：配置后启用 DeepSeek 全能对话与视觉大模型课表直读
# LLM_API_KEY=<your_llm_api_key>
# LLM_BASE_URL=https://api.deepseek.com
# LLM_MODEL=deepseek-chat
# LLM_VISION_MODEL=<your_vision_model>
```

### 2. 启动与测试命令（PowerShell）
```powershell
# 1. 确保 PostgreSQL 容器运行
docker start lifepilot-postgres

# 2. 运行全部 76 项后端测试
.\.venv\Scripts\python.exe backend\manage.py test

# 3. 检查前端 JS 语法
Get-ChildItem web\public\*.js | ForEach-Object { node --check $_.FullName }

# 4. 启动本地服务（默认 http://127.0.0.1:8000/）
.\.venv\Scripts\python.exe backend\manage.py
```

---

## 六、推荐的代码质量与 Bug 检查插件

- **SonarQube**（`antigravity-plugins-partners/plugin/sonarqube`）：覆盖 7,500+ 规则，在编码循环中自动检测 Bug、安全漏洞、代码异味与密钥泄露。
- **CodeRabbit**（`antigravity-plugins-partners/plugin/coderabbit`）：面向 AI 辅助开发的智能 Code Review 与变更治理工具，适合每次提交或 PR 前做深度审查。
