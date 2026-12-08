# 课拾 · Android

面向手机课堂记录的原生 Android 应用。应用代码全部使用 Java，首版数据保存在本机，不需要服务器或账号。

## 查看与安装

使用 Android Studio 打开项目根目录，等待 Gradle 同步后运行 `app`。最低 Android 8.0（API 26），编译 SDK 37，JDK 17 或更高版本。

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:lintDebug
.\gradlew.bat :app:assembleCompact
```

安装包可在 `app/build/outputs/apk/compact/` 取得。64 位 ARM 手机使用 `app-arm64-v8a-compact.apk`，x86_64 模拟器使用 `app-x86_64-compact.apk`。调试包位于 `app/build/outputs/apk/debug/`。安装包沿用项目的开发签名。

本地 `local.properties` 仅记录开发机 SDK 路径，不应提交。其他电脑可让 Android Studio 自动生成。

## 四个页面

| 页面 | 当前实现 |
| --- | --- |
| 首页 | 课程/资料数量、系统相机拍照并保存原图、麦克风权限申请、开始/结束录音、最近记录 |
| 课程 | 手动填写课程名/时间/地点/老师、课程详情、关联文档/照片/录音/文字导图、未分类资料 |
| 复习 | 输入内容或选取已有笔记、本地规则生成清单和开放式自测题、勾选进度、导出复习内容 |
| 设置 | AI 接口配置、加密保存密钥、三档字体、四种主题色、TXT/PNG 导出 |

首次启动内置三门示例课程，以及标明“示例”的高数笔记和文字导图，用于查看页面结构。真实资料可自行添加并持久保存。

### 记录与管理

- 拍照和录音结束后选择所属课程，也可以先保存到“未分类资料”。
- 课程详情中可以新建文档/思维导图；资料详情支持重新关联课程。
- 思维导图首版以文字树呈现，可手动编辑；尚不是可拖动的图形画布。
- 录音在应用进入后台时自动停止并保存，首版不提供后台持续录音。
- 资料支持查看、编辑文本和确认删除；当前没有回收站。
- 录音、照片存储在应用私有目录；卸载应用将删除数据。TXT/PNG 导出结果保存在用户选择的位置。
- PNG 导出有高度限制，长文请使用 TXT。当前不提供原始媒体的独立导出入口。

## 录音转写与总结

在录音详情点击「转为文字」即可开始。首次使用需安装离线语音包，也可以在「设置 → 录音转写」补充英语包。点击「下载」后可在系统通知中查看进度，也支持导入官方 ZIP。

安装两种语音包后，应用会自动识别录音的主要语言。逐位报数也会自动识别。「重新转写」沿用同一份文档。录音转写默认在本机进行，录音和转写文字保存在设备上。

如需使用在线模型，可在「设置 → 录音转写」开启「允许联网转写」。连接 TokenDance 官方网关后，确认发送录音即可使用在线转写。另行开启「用 AI 校订转写文字」后，本机转写的文字会发送给已配置的 AI 服务校订。

生成课堂笔记时，应用将识别出的文字交给设置中的主模型整理。模型可用性和计费以服务商为准。API Key 通过 Android Keystore 加密保存。

## 代码结构

```text
app/src/main/
├── AndroidManifest.xml
├── java/com/keji/notes/
│   ├── MainActivity.java   # 页面导航、首页、课程、媒体与导出
│   ├── ReviewPage.java     # 复习页面、本地清单与自测演示
│   ├── SettingsPage.java   # 模型配置、字体与主题设置
│   ├── DataStore.java      # JSON/SharedPreferences 本地资料仓库
│   ├── Ui.java             # 原生控件样式与布局工具
│   ├── PhotoProvider.java  # 相机写入原图的临时 URI 授权
│   └── SecretStore.java    # Android Keystore 密钥加密
└── res/drawable/ic_launcher.xml
```

### 数据关系

`Course(id, name, time, place, teacher)` → 多个 `Material(id, course, type, title, content, path, date)`。

资料类型为文档、图片、录音、思维导图。复习素材和勾选进度单独保存，外观与模型配置保存在设置中。小规模原型使用 JSON；正式版建议迁移到结构化数据库，增加课程日期、学期、资料索引和数据库版本迁移。

### 后续扩展

1. 课程编辑、每周课表和历史学期筛选。
2. 为图片识别和录音转写结果添加原图标注或录音时间点。
3. 文档与可交互思维导图的双向整理。
4. PDF / Word / 原始媒体导出、回收站和备份恢复。
5. 云同步与通用 Java 后端 API，再由 iOS 客户端复用。当前原生 Java 安卓界面不会直接运行在 iOS。

## 离线录音处理

### 内置 Fun-ASR-Nano 版

在 Windows 运行 `pwsh -File scripts/Prepare-FunAsrModel.ps1` 准备 INT8 权重，再运行 `.\gradlew.bat -PbundleFunAsr :app:assembleCompact`。已有上游模型压缩包时，可给脚本传入 `-Archive`。模型文件齐全时，APK 会内置约 1 GB 的 Fun-ASR-Nano-2512 权重和词表，适用于 64 位安卓。首次从录音详情转写时会在本机准备权重，所需空间约 1 GB。识别在本机完成。

模型来自 [QwenAudio Fun-ASR](https://github.com/QwenAudio/Fun-ASR)，Android 推理使用 [sherpa-onnx 的 INT8 转换版](https://k2-fsa.github.io/sherpa/onnx/funasr-nano/pretrained.html)。

默认 APK 内置 Silero VAD 和 GTCRN。首次使用中文离线转写时，在「设置 → 录音转写 → 中文包」下载，或导入 `dist/vosk-model-small-cn-0.22.zip`。覆盖升级时，已安装的语音包可继续使用。需要在 APK 中内置中文包时，用 `-PbundleChineseSpeech` 构建。可在「设置 → 离线语音处理模型」导入更多模型。增强和分离结果保存为新的录音，可以从录音详情切换回原声，再对增强录音重新识别。

| 扩展能力 | 模型包 |
| --- | --- |
| Vosk 英语转写 | 设置中的英语语音包 |
| SenseVoice 多语言识别 | `model.int8.onnx` 和 `tokens.txt` |
| 说话人编号 | `3dspeaker_speech_eres2net_base_sv_zh-cn_3dspeaker_16k.onnx` |

在 Windows 上运行 `pwsh -File scripts/Prepare-SherpaModels.ps1` 可准备扩展 ZIP，输出在 `dist`。说话人按声音特征编号，重叠发言和快速交替可能被合并。分离后的背景残差中可能仍有人声。

在录音前选择普通、远距离或高噪声模式。普通模式优先用 MIC，远距离模式在系统声明支持时先试 UNPROCESSED，高噪声模式优先用 VOICE_RECOGNITION。优先保存 16 kHz、单声道、16 位 PCM WAV，约 1.92 MB/分钟。PCM 初始化失败时使用 AAC。录音中按近期音量和削波显示提示，录音详情同时保留整段 RMS、峰值、削波比例和按音量估算的有声占比。

录音详情的「识别方案对照」可用同一中文模型查看 A 原声加人声检测、B 原声直接识别、C 动态增益、D GTCRN 加动态增益、E GTCRN 加动态增益和人声检测。Silero 初始阈值 0.30，最短约 128 毫秒，保留语音前后缓冲。没有检出人声时保留完整波形用于识别。Vosk 的最终结果及词级时间戳保留在对应文档。普通模式先试原声，远距离模式先试动态增益，高噪声模式先试 GTCRN 加增益。遇到低覆盖或低可信结果时会重试。带时间戳的原始识别内容与 AI 总结内容分别保留。

### 合成样本对照

Android 模拟器断网测试使用 Windows 普通话合成的 8 位随机数字和 24 字中文句子。每段测试原始音量、13% 音量、13% 音量加噪声三个条件。表中记录字符错误数，分母为参考字符数。标点和空格不参加计分。

| 样本 | A | B | C | D | E |
| --- | ---: | ---: | ---: | ---: | ---: |
| 数字原声 | 3/8 | 3/8 | 2/8 | 2/8 | 2/8 |
| 数字弱音量 | 2/8 | 2/8 | 2/8 | 2/8 | 2/8 |
| 数字弱音量加噪 | 2/8 | 2/8 | 2/8 | 2/8 | 2/8 |
| 句子原声 | 0/24 | 0/24 | 0/24 | 0/24 | 0/24 |
| 句子弱音量 | 0/24 | 0/24 | 0/24 | 0/24 | 0/24 |
| 句子弱音量加噪 | 2/24 | 2/24 | 1/24 | 0/24 | 0/24 |

30 次对照中，单次处理约 1.9 至 4.1 秒，进程 PSS 约 122 至 145 MiB。噪声句子的 C 方案漏 1 字，其余错误均为替换。D 与 E 在这批样本上错误率相同，故高噪声默认试 D。真实手机距离、房间混响、硬件 AGC 的效果、不同模型的识别率和电量消耗尚未测量。

构建使用 [sherpa-onnx 2.0.3](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.3) 的 Android AAR，放在 `dist/sherpa/sherpa-onnx-2.0.3.aar`。

内置权重来自 [Vosk 模型发布页](https://alphacephei.com/vosk/models)、[sherpa-onnx VAD 模型发布页](https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models) 和 [GTCRN 模型发布页](https://github.com/k2-fsa/sherpa-onnx/releases/tag/speech-enhancement-models)。

