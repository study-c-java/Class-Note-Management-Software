# 初版验证记录

- `gradlew.bat --offline :app:assembleDebug :app:lintDebug`：通过，Lint 无错误，保留 SDK/工具版本与国际化建议警告。
- Android 15 / API 35 x86_64 模拟器：APK 安装成功，应用启动成功。
- 首页、课程、复习、设置：逐页切换并截图检查。
- 复习页：选取示例笔记，生成结果中出现复习清单。
- 录音：授予麦克风权限后启动、结束，出现所属课程选择框。模拟器测试未验证真实麦克风音质。
- 运行检查过程中未发现 AndroidRuntime 崩溃日志。
- APK 使用 apksigner 验证开发签名。

尚需真机验证：不同厂商相机原图返回、实际课堂录音音质、媒体播放、系统文件选择器导出、字体与配色的多尺寸适配、低内存与进程回收场景。真实 AI/OCR/转写接口尚未实现。

页面截图位于 `docs/screenshots/`，四页拼图为 `docs/preview.png`。APK 副本为 `dist/keji-ai-v0.1.0-debug.apk`。
