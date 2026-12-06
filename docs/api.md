# Web MVP 0.4 接口

0.4新增 `POST /tasks` 直接创建已确认任务，字段沿用TaskFields并可带timezone（默认Asia/Shanghai）。可选UUID格式Idempotency-Key；同请求重试返回原任务，后续编辑不被重放覆盖；键被用于不同正文或原任务已删除则409。同事务保存手动来源与任务，不伪装规则提取。

任务新增notes（默认空字符串，最多4000字）、tags（默认空数组，最多5项，每项去首尾空格后1–20字，去重）；PATCH仍只改提交字段。completed_at是只读服务端字段，首次完成记录时刻，重复完成保留、恢复待办清除。旧数据响应兼容默认值，不补造历史完成时刻。

`GET /calendar/export?start_at=带时区时间&end_at=带时区时间` 下载ICS，区间大于零且不超过31天。业务密钥仍须请求头携带。只导出相交固定日程和已确认安排；相交计划过期返回409，未确认方案排除。固定日程POST现在支持UUID Idempotency-Key，相同数据重试返回原记录，不同数据409。

默认 `http://127.0.0.1:8000`。业务接口接受 Web 登录后的会话 Cookie，Android 和脚本也可继续提供 `X-API-Key` 头，值为本地 `.env` 的 `API_TOKEN`。`/docs` 为自动生成的接口文档。

本机工作空间有一个管理员账号。`GET /account/session` 返回账号设置状态及当前已登录资料；`POST /account/setup` 只在未设置时接受旧密钥、账号和新密码。`POST /account/login` 接受账号和密码并建立浏览器会话。`PATCH /account/profile` 可修改昵称、邮箱和简介。`POST /account/password` 用当前密码确认后修改密码，并让其他会话失效。`POST /account/logout` 撤销当前会话。

| 方法 | 路径 | 行为 |
|---|---|---|
| GET | /health | 检查 PostgreSQL 连接；报告解析引擎（`llm-multimodal-v1` / `rules-v1`）、`llm_configured`、`vision_enabled`、`ocr_available` 与 `ocr_engine` |
| POST | /sources | 保存原始 text、timezone 及可选 Base64 截图（`image_data` + `image_mime`，最大 5MB），返回来源 ID、服务端 created_at |
| GET | /sources | 收集箱，按创建时间倒序（含 `has_image` 标记，不携带大体积图片字节） |
| GET | /sources/{id} | 来源、可选截图预览数据、OCR 识别原文及已持久化候选 |
| POST | /sources/{id}/extract | 端云协同多模态抽取（视觉大模型 或 本地中文 OCR + DeepSeek/离线规则 + 原文证据锚定核验）；返回 `candidates`、`ocr_text`、`ocr_engine` 与 `confirmed_indices` |
| DELETE | /sources/{id} | 级联删除原文、候选及该来源的正式任务 |
| POST | /sources/{id}/candidates/{index}/confirm | 修改并确认一个候选，创建正式任务；重复调用返回原任务，不覆盖后续编辑 |
| POST | /sources/{id}/candidates/{index}/update-task | 根据新消息更新选定旧任务，校验版本、保留变更记录 |
| GET | /tasks | 正式任务，按创建时间倒序 |
| PATCH | /tasks/{id} | 修改任务字段或状态，部分更新 |
| DELETE | /tasks/{id} | 删除任务，保留原文 |
| GET | /tasks/{id}/updates | 查看新消息变更的前后值、来源与时间；目标不存在404 |
| GET | /calendar/events | 固定日程列表 |
| POST | /calendar/events | 创建固定日程 |
| PATCH | /calendar/events/{id} | 只修改提交字段，合并后验证时间区间与重叠 |
| DELETE | /calendar/events/{id} | 删除固定日程，旧计划保留但快照过期 |
| POST | /plans/generate | 生成待确认方案，不替换当前计划 |
| GET | /plans/state | 当前confirmed及proposal，可为空；包含is_stale |
| GET | /plans/{id} | 单个历史版本 |
| POST | /plans/{id}/replan | 基于当前已确认版本生成局部调整，保留仍可行的旧时段 |
| POST | /plans/{id}/confirm | 校验版本、任务/日程快照和时间后确认；同一当前版本确认幂等 |
| POST | /plans/{id}/reject | 取消待确认方案，不改已确认计划；重复取消幂等 |

确认字段：`title` 必填非空，最多200字；`location` 可空、最多200字；`deadline` 可空，否则必须包含时区；`duration_minutes` 可空，否则为1~1440整数；`priority` 为 `low/normal/high`，默认 normal。

来源 `text` 最多10000字；`timezone` 默认为 Asia/Shanghai，必须是有效 IANA 时区。候选的 `confidence=null`，因为规则解析没有经校准的概率；`uncertainties` 提示未知字段。`evidence` 与 `original_time_expression` 保留提取片段；来源同时保留完整原文。

创建来源可选传入UUID格式的 `Idempotency-Key` 请求头。重试沿用同一标识与相同正文时返回同一来源；同一标识用于不同内容时返回409。Web和Android均使用该能力处理服务器保存后响应丢失的重试，防止产生重复来源。

`/` 和 `/app.js`、`/styles.css` 等Web静态文件无需业务密钥；它们不包含凭据。业务API仍要求密钥。页面设置同源CSP，禁止内联脚本与跨站嵌入，响应禁止缓存。静态根目录仅为 `web/public`，项目根目录和`.env`不在公开范围。

任务状态 `todo/done/postponed`。延期只修改状态，不自动重排。确认及更新不接受额外字段；来源证据不可由客户端伪造或覆盖。

401=密钥不正确，404=记录或候选不存在，409=尚未提取，422=字段校验失败，503=数据库暂不可用。SQL通过参数传值；确认在来源行锁下执行，且(source_id,candidate_index)有唯一约束。

## 排程约束与版本

生成正文为带时区的 `start_at`、`end_at`，区间大于零、不超过7天且未结束；`buffer_minutes` 是0–120整数，默认10；可选 `respect_rest_hours`（默认 `true`），在跨天/白天窗口自动避开夜间作息（23:00–08:00）。日程要求 `title` 非空且不超过200字、带时区的开始/结束，结束晚于开始；日程不能重叠。PATCH不能传null。任务和日程只提交实际编辑字段，未编辑字段以服务器最新值为准；双方改同字段时后一次保存生效。

方案采用 `smart-spatiotemporal-v2` 时空约束与顺路连办排程引擎，保存所用设置、任务时段（含 `chained_with_previous`、`buffer_saved_minutes`、`venue_hours`）、固定日程、未排原因、warnings与changes（added/moved/removed/unchanged，含before/after/reason）。支持常见校园/生活场馆开放时段感知（如图书馆 08:00–22:00、快递驿站 09:00–21:00、教务处 08:30–17:30），同地点连续任务可豁免往返缓冲实现顺路连办；缺耗时不猜测，缺截止则仅在所选区间安排并提示核对；已完成任务不安排。边缘日程的缓冲也进入快照。

全工作空间只有一份confirmed和一份draft，旧版本保留。生成新方案会取代旧draft；确认取代旧confirmed。确认与日程写入通过事务锁串行，快照读取锁防止校验中发生任务写入。陈旧输入、旧方案版本、已过安排时刻返回409；整个窗口已过的空方案也不能确认。`is_stale`表示输入快照变化；仅时间流逝导致的失效由确认接口再次检查。

局部调整在两种策略结果不同时返回 `alternatives`，每项含 `key`（stable/rebuild）、label、items、unscheduled、changes及metrics。metrics为scheduled_count、unscheduled_count、moved_count、shift_minutes；最后一项为仍在计划中且移动的任务开始时间变化绝对值之和，不把新增或移除任务混入移动分钟。

确认可传 `{"option":"stable"}` 或 `{"option":"rebuild"}`；不传正文默认原策略，兼容旧客户端。不存在的选项422，同一已确认策略重试幂等；同一计划按其他策略已确认则409。选择预览只保留于浏览器，确认时才原子写入。

## 关键核对与消息更新

提取响应每个candidate增加review.questions和review.related_tasks。问题包含field/title/reason，按关联决策、耗时、未识别时间排序；关联是有限标题词语匹配，最多3项，没有概率分数，不自动合并。客户端可手动选择其他任务，填写后隐藏对应问题；缺字段仍可暂存，排程继续明确未排原因。

任务返回只读revision（规范化data的SHA256）。update-task正文：task_id、expected_revision、fields；fields使用任务PATCH字段规则且必须非空，只更新所选字段。过期revision409，来源/候选/目标缺失404；同候选已经新建与已更新之间不能互换，返回409。相同更新正文和原revision重试只产生一条记录，后续其他编辑不会被重放覆盖。

更新事务锁定来源和目标任务，task_updates保存前后快照、指定字段与来源引用；原任务evidence保持不变。删除更新来源级联移除该来源的变更记录，原任务当前值不回退；删除原始来源仍级联删除其任务及关联历史。Web删除确认中明确说明此差异。当前没有历史撤销/回滚功能。
