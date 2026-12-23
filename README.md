# 天龙任务助手 v3.0（root 直驱版）

面向 MuMu 模拟器 1280×720 横屏 / Android 12 / DPI 240 / 已 root 的《天龙八部手游》日常任务辅助。
仅做 UI 层模拟点击，不读写内存、不改客户端、不破解协议。可能违反游戏用户协议，请仅个人自用并自行承担风险。

## 为什么推倒重做

v2 依赖「无障碍服务已连接 + 系统 `takeScreenshot` API + 悬浮窗权限」。只要其中任一环没生效，点开始就会静默无反应，界面上也看不出原因。

v3 换成完全不同的一条路：**root shell 直接驱动**。

| 能力 | v3 实现 |
| --- | --- |
| 截图 | `su -c "screencap -p"`，读 PNG 字节流，系统级帧缓冲，FLAG_SECURE 拦不住 |
| 点击 | `su -c "input tap x y"`，等价于真实触摸，APK 无需在前台 |
| 坐标 | screencap 位图即 1280×720，OCR 框坐标与 input 坐标直接对应，无需换算 |
| 识别 | ML Kit 中文 OCR（模型打包在 APK 内，无需 Play 服务下载） |
| 保活 | 前台服务 RunnerService，切回游戏后照常运行 |
| 权限 | **不需要无障碍服务、不需要悬浮窗权限、不需要存储权限** |

每一步的 OCR 原文、判定理由、点击坐标都实时打在界面日志里，并落盘到
`/sdcard/Android/data/com.mumutianlong.assistant/files/mumutianlong.log`。

## 使用步骤

1. 从 GitHub Actions 的 `mumutianlong-debug-apk` artifact 下载并解压 `app-debug.apk`，安装到 MuMu。
2. 首次打开点 **环境自检**，确认 5 项结果：
   - `[1/5] root 权限` 必须出现 `uid=0`；若失败，检查 MuMu 的 root 开关并给本应用授权。
   - `[2/5] input 注入命令` 应输出 `/system/bin/input`。
   - `[3/5] screencap 截图` 应为 `1280x720`。
   - `[4/5] 中文 OCR` 应识别到当前画面的文字（切到游戏活动列表再测更准）。
3. 点 **测试点击**，会执行 `input tap 640 360`。**这一步能直接区分「注入不生效」与「识别没找到目标」**：如果游戏内出现触摸反馈，说明 root 通道完全正常。
4. 切到游戏，停在活动/日常列表，回到助手点 **开始**，再切回游戏。前台服务会持续运行。
5. 点 **停止** 结束。全部勾选任务跑满次数后自动停止。

## 界面功能

- **任务队列**：13 项分「每日任务 / 夺宝马贼 / 每日副本」三组，取消勾选即跳过；顺序固定为 每日任务 → 夺宝马贼 → 每日副本。
- **环境自检**：root / input / screencap / OCR 四项实测 + 点击测试指引。
- **测试点击**：实际注入一次点击，验证注入通道。
- **AI 设置**（可选）：默认智谱 `glm-4v-flash`（完全免费），endpoint 与 model 可改，Key 加密保存在本机、不会上传。不填 Key 即纯离线零费用；仅当本地规则连续 3 帧找不到目标时才调用，失败自动降级为等待。
- **清空日志**：清空界面日志。

## 执行逻辑

前台服务每 2 秒循环：`screencap` → 中文 OCR → `Brain.decide` 选一个安全目标 → `input tap`（±4px 抖动、1.4 秒节流）→ 记录 → 等待。

决策优先级：异常弹窗关闭 → 通关结算领取 → 失败/次数用尽 → 开启游戏自带自动战斗 → 当前任务同行按钮 → 通用入口/确认按钮 → AI 兜底。
含充值、购买、礼包、元宝、退出登录、设置等词的文本行一律排除，顶部/底部边缘行也排除。

判定完成依据明确文案（通关/胜利/副本结算等），累计达到该任务每日次数后进入下一项。

## 校准

首版仍是内置通用词表，未经实机截图逐像素校准。哪个任务不准，把日志里的「OCR N 行」原文回传，改 `TaskFlows.kt` 的
`aliases` / `ENTRY_WORDS` / `COMPLETE_WORDS` 与 `limit` 即可，push 后 GitHub Actions 自动重新云编译。
`Brain.kt` 里的同行匹配阈值 `height * 0.14f` 也可能需要按实际列表行高调整。

## 云端构建

push 到 `main` 或手动触发 workflow，`.github/workflows/android.yml` 执行 `gradle assembleDebug` 并上传 artifact。
失败时编译错误会写成 check-run annotations，日志尾部与 APK 路径以 notice 输出，便于远程排查。

技术栈：Kotlin / minSdk 26 / targetSdk 32 / compileSdk 35 / Gradle 8.7 / JDK 17 / ML Kit text-recognition-chinese 16.0.1。
