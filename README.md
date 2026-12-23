# 天龙八部手游自动任务助手

Android 原生 Kotlin 项目，目标设备为 MuMu 模拟器 / Android 12 / 横屏 1280×720。

## 版本 1.0.0 当前能力
- 中文 OCR（ML Kit Chinese Text Recognition）
- Android 11+ AccessibilityService 屏幕截图
- OCR 识别已勾选任务名称，并优先定位同一活动卡片行的“参加/前往”文字
- 根据截图尺寸与设备屏幕尺寸换算点击坐标，通过无障碍手势执行
- 无障碍节点识别作为备用路径
- 任务勾选、运行状态和最近识别状态显示
- 点击节流、识别失败状态提示、用户随时停止

## 安装与首次使用
1. 从 GitHub Actions 下载 `mumutianlong-debug-apk` artifact 中的 APK。
2. 安装到 MuMu Android 12 实例。
3. 在 Android 设置 → 无障碍中启用“天龙任务助手”。
4. 打开助手，选择任务，点击开始。
5. 切换到游戏活动列表，观察状态和实际点击位置。

## 当前边界（请务必阅读）
1. OCR 可识别文字，但按钮与文字的同行关联仍需在实际 MuMu 分辨率下验证。
2. 目前实现的是任务入口/参加/前往按钮识别点击，不代表所有活动都已具备完整副本流程。
3. 组队确认、战斗技能选择、BOSS机制、通关判断、奖励领取、断线恢复等流程没有足够截图和验证规则，当前不会盲目点击。
4. 部分游戏画面可能被系统安全策略阻止截图；此时会回退到无障碍文字节点识别。
5. 这是 Debug APK，尚未签名为正式发布版本。需要真机/模拟器验证后再做 release 签名。

## 构建
GitHub Actions 在 push main 或手动触发时运行 `gradle assembleDebug` 并上传 APK artifact。
