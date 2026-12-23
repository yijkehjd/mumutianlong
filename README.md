# 天龙八部手游 · 自动任务助手

Android 原生 Kotlin 项目。目标环境：MuMu 模拟器 / Android 12 / 已 root / 横屏 1280×720 / DPI 240 / 满级角色。

**仅做 UI 层模拟点击**：无障碍截图 + 中文 OCR + 无障碍手势。不读写游戏内存、不破解协议、不修改客户端、不做加速。使用游戏辅助类工具可能违反游戏用户协议并带来封号风险，请自行评估，仅限个人自用。

## 2.0.0 能力

- **混合识别**：本地 ML Kit 中文 OCR + 关键词/同行按钮关联为主；仅当场景未知、置信度低或连续无进展时，才调用免费视觉模型兜底判断场景与按钮框。AI 失败自动降级回本地规则。
- **三套内置流程**：每日任务 → 夺宝马贼 → 每日副本，共 13 个任务项，按每日次数上限推进。界面勾选直接控制队列。
- **场景状态机**：活动列表 / 任务详情 / 组队 / 战斗 / 结算 / 异常弹窗 / 未知。每种场景有对应的可点词表与禁点词表（充值、购买、礼包、退出登录等一律排除）。
- **战斗交给游戏**：只负责点「自动战斗/参加/扫荡」，不做血条、技能、复活、走位；设战斗超时兜底。
- **完成判定**：必须连续两帧识别到明确通关文案才计入次数，画面静止不判完成。
- **悬浮窗 + 急停**：单击悬浮窗开始/停止，双击悬浮窗或连按两次音量下急停；悬浮窗可拖动。
- **root 截图兜底**：系统 `takeScreenshot` 失败（含 FLAG_SECURE）时用 `su -c screencap -p` 取帧，再降级到无障碍文字节点。
- **点击安全**：点击节流、同目标长节流、±6px 随机抖动、状态栏区域排除。
- **AI 接口**：默认智谱 `glm-4v-flash`（官方标注为完全免费的图像理解模型，有速率限制），兼容 OpenAI `chat/completions` + `image_url` Base64。不配置 Key 即纯离线运行。

## 主要文件

| 文件 | 作用 |
| --- | --- |
| `TaskFlows.kt` | 全部可调参数、关键词表、13 项任务队列与顺序 |
| `FlowModels.kt` | 场景/任务/识别结果数据模型 |
| `SceneRecognizer.kt` | 离线 OCR → 场景判定 + 唯一安全点击目标 |
| `GameAccessibilityService.kt` | 截图、主循环、状态机、手势、急停、降级链 |
| `AiVisionClient.kt` | 免费视觉模型兜底（限流 + JSON 稳健解析） |
| `OverlayController.kt` | 悬浮窗与双击急停 |
| `MainActivity.kt` | 任务勾选、权限引导、AI 设置、运行状态 |

## 安装与首次使用

1. 从 GitHub Actions 下载 `mumutianlong-debug-apk` artifact 中的 APK，安装到 MuMu Android 12 实例。
2. 打开助手 → 「悬浮窗权限」授予；「打开无障碍设置」启用「天龙任务助手」。
3. 可选：「AI 视觉识别设置」填写智谱 API Key 并打开开关（不填则纯本地 OCR）。
4. 进入游戏并停在活动/日常列表，单击悬浮窗或点「开始」。
5. 观察悬浮窗与主界面的状态文字；随时双击悬浮窗或连按两次音量下急停。

## 校准说明

首版是通用引擎 + 内置默认词表/次数，没有针对实机截图逐像素校准。若某任务识别不准，优先调整 `TaskFlows.kt` 里的：

- `ENTRY_WORDS` / `CONFIRM_WORDS` / `COMPLETE_WORDS` / `FAIL_WORDS`
- 各 `TaskDef` 的 `aliases`、`dailyLimit`、`battleTimeoutMs`
- `CYCLE_MS`、`CONFIDENCE_THRESHOLD`、`STALL_LIMIT`

## 云端构建

GitHub Actions 在 push `main` 或手动触发时运行 `gradle assembleDebug`，上传 APK artifact 并清理旧 artifact。当前交付为 Debug 签名 APK。
