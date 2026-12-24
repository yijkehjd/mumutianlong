# 天龙任务助手 v4.0（多通道引擎）

面向 MuMu 模拟器 1280×720 横屏 / Android 12 / DPI 240 的《天龙八部手游》日常任务辅助。
仅做 UI 层模拟点击，不读写内存、不改客户端、不破解协议。可能违反游戏用户协议，请仅个人自用并自行承担风险。

## v4 解决了什么

v3 只有一条 `su` 通道：MuMu 的「Root 权限开关」未必给普通 App 提供可用的 `su` 二进制或授权，一旦 `su` 失败，整个引擎静默停摆且界面不显示原因 —— 这就是「打开没反应」。

v4 改成 **通道探测 + 自动降级 + 打开即自检**：

| 项目 | v4 实现 |
| --- | --- |
| 通道探测 | 依次尝试 `su`、`/system/bin/su`、`/system/xbin/su`、`/sbin/su`、Magisk 路径，取第一个返回 `uid=0` 的 |
| 主通道 | `screencap -p` 读 PNG 字节流 + `input tap`（含 `/system/bin/input`、`sh -c` 变体重试） |
| 兼容通道 | root 不可用或注入被 `INJECT_EVENTS` 拒绝时，**自动切换**到无障碍服务的 `dispatchGesture` + `takeScreenshot` |
| 自动诊断 | 打开 App 即在后台跑 4 项实测，界面四盏状态灯（ROOT / 截图 / OCR / 注入）实时显示 |
| 点击验证 | 诊断末尾在空白区真实注入一次点击，前后截图对比**像素变化率**，量化证明注入是否生效 |
| UI | XML 卡片式深色界面、渐变按钮、状态灯徽章、等宽日志面板 |

兼容通道的服务 `TapAccessibilityService` **只做手势与截图，不含任何任务逻辑**，避免 v2 那种单体无障碍服务一处失效全盘停摆。

## 使用步骤

1. 从 GitHub Actions 的 `mumutianlong-debug-apk` artifact 下载解压 `app-debug.apk`，安装到 MuMu。
2. 打开 App，等几秒看**环境通道状态**：
   - 四盏灯全绿 + 「环境就绪」→ 直接可用。
   - ROOT 灯显示金色「兼容通道」→ 说明 su 不可用但无障碍通道已接管，同样可用。
   - 出现红字「环境未就绪」→ 点 **兼容模式** 按钮，在系统设置里开启「天龙任务助手 · 兼容通道」，返回后点 **重新自检**。
3. 点 **测试点击**：3 秒后在屏幕中心 (640,360) 真实注入一次，期间切回游戏即可观察触摸反馈；日志还会给出点击区域像素变化率。
4. 切到游戏，停在活动/日常列表，回助手点 **开始**，再切回游戏。前台服务持续运行。
5. 点 **停止** 结束；全部勾选任务跑满次数后自动停止。

## 界面功能

- 开始 / 停止、重新自检、测试点击、兼容模式、AI 设置、清空日志
- 四盏状态灯 + 运行状态徽章 + 当前通道显示
- 13 项任务分三组勾选，顺序固定：每日任务 → 夺宝马贼 → 每日副本
- 右侧日志面板：每步 OCR 原文、判定理由、点击坐标，同步落盘
  `/sdcard/Android/data/com.mumutianlong.assistant/files/mumutianlong.log`

**AI 设置**（可选）：默认智谱 `glm-4v-flash`（完全免费），Key 加密保存在本机、不上传。不填即纯离线零费用；仅当本地规则连续 3 帧找不到目标时调用，失败自动降级为等待。

## 执行逻辑

前台服务每 2 秒循环：截图 → 中文 OCR（ML Kit 打包模型，无需 Play 服务）→ `Brain.decide` 选一个安全目标 → 点击（±4px 抖动、1.4 秒节流）→ 记录 → 等待。

决策优先级：异常弹窗关闭 → 通关结算领取 → 失败/次数用尽 → 开启游戏自带自动战斗 → 当前任务同行按钮 → 通用入口/确认按钮 → AI 兜底。
含充值、购买、礼包、元宝、退出登录、设置等词的文本行一律排除。完成计数有 6 秒节流，避免结算画面重复计数。

## 校准

内置通用词表未经实机截图逐像素校准。哪个任务不准，把日志里「OCR N 行」原文回传，改 `TaskFlows.kt` 的
`aliases` / `ENTRY_WORDS` / `COMPLETE_WORDS` 与 `limit` 即可，push 后自动重新云编译。
`Brain.kt` 的同行匹配阈值 `height * 0.14f` 也可能需要按实际列表行高调整。

## 云端构建

push 到 `main` 或手动触发 workflow，`.github/workflows/android.yml` 执行 `gradle assembleDebug` 并上传 artifact。
失败时编译错误写成 check-run annotations，日志尾部与 APK 路径以 notice 输出，便于远程排查。

技术栈：Kotlin / minSdk 26 / targetSdk 32 / compileSdk 35 / Gradle 8.7 / JDK 17 / ML Kit text-recognition-chinese 16.0.1。
