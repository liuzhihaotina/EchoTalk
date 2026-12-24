# EchoTalk · 英语口语陪练 App

一个安卓端的英语口语练习应用。你自己填 LLM 的 baseurl / API key / model ID，可以说话也可以打字，AI 可以用文字回你、也可以直接说话给你听。

**当前状态：功能完整，可用于日常练习。** 核心功能已全部实现：多模态音频、自动降级、批量导入配置、上下文管理、会话持久化、词汇记忆系统。

---

## 它是怎么处理"多模态 vs 非多模态"的

这是你提的核心问题。App 分三层判断模型有没有音频能力：

1. **按模型名猜**：名字里有 `omni` / `realtime` / `gpt-4o-audio` 的，当成"能听也能说"；`qwen2-audio` / `voxtral` 这类当成"只能听"。
2. **手动覆盖**：设置页里可以强制指定，猜错了你自己改。
3. **运行时自我纠正**：如果服务端拒绝了音频请求，`ApiException.looksLikeAudioUnsupported` 会识别出来，记住这个模型不支持，然后自动重试——先降级掉音频输出（改走 TTS），还不行就再降级掉音频输入（先转成文字再发）。你不会看到一轮对话直接失败。

第 3 层是关键。你换模型的时候不用去设置页调参数，第一次请求失败它自己就学会了。

### 用模型自身音频能力时的几个坑（已处理）

- **必须开 stream**：Qwen-Omni 这类接口在非流式下会拒绝音频输出，所以只要请求音频，代码里一律 `stream: true`。
- **base64 分块边界**：音频以 base64 分片走 SSE 过来，分片长度不一定是 4 的倍数，直接逐片解码会错。`Base64Accumulator` 会把不足 4 字符的余量留到下一片再拼。
- **裸 PCM 没有文件头**：有的服务返回完整 WAV，有的直接甩裸 PCM16。`ensurePlayableAudio` 会嗅探 RIFF/ID3/OggS/ftyp 头，是裸 PCM 就按 24kHz 补一个 WAV 头。采样率做成了设置项，因为填错了声音会变成「花栗鼠」或者慢放。

---

## 功能

### 配置管理
- **批量导入**：一次性粘贴多个 API 服务商，自动获取模型列表（详见 `BATCH_IMPORT.md`）
- **配置方案**：保存完整配置（端点 + 模型 + ASR/TTS），一键切换（如"日常"、"工作"）
- **智能分类**：自动识别主对话 / 语音识别 / 语音合成模型
- **能力检测**：自动判断模型是否支持音频输入/输出，运行时自动降级

### 语音对话
- 按住麦克风录音（16kHz 单声道 WAV），松手发送
- 键盘上方一排 chip 切换回复方式：Text / Voice / Both，每轮都能换，不用进设置
- 顶栏实时显示当前链路，比如 `model audio-in · model voice` 或 `ASR: server · TTS: server`，你随时知道走的哪条路
- 可以回放自己的录音（"Hear myself"），练发音的时候挺有用
- ASR 选 `device` 时用手机自带识别，此时没有录音文件可回放，麦克风变成点一下就听、停顿自动结束，界面上会说明

### 练习辅助
- **场景化练习**：12 个预设场景（咖啡店、面试、机场……）+ 可自定义人设
- **水平适配**：初级 / 中级 / 高级，影响 AI 的词汇难度和纠错力度
- **Coach 批改**：独立请求分析你的表达，以卡片形式显示（避免语音模式下被朗读）
- **思考模式**：支持 o1/o3/DeepSeek-R1 等推理模型的强度调节（Normal/Low/Medium/High/Extended）

### 上下文管理
- **自动检测**：识别 100+ 种模型的上下文窗口大小（GPT-4o 128K、Claude 200K、Gemini 2M 等）
- **实时监控**：顶栏显示 token 使用率，颜色警告（绿/黄/橙/红）
- **自动压缩**：达到 80% 阈值时自动清理旧消息，保留最新对话
- **手动控制**：点击 token 指示器查看详情，可主动压缩
- 详见 `CONTEXT_MANAGEMENT.md`

### 会话管理
- **持久化存储**：对话历史和音频文件自动保存到本地
- **会话列表**：查看所有历史对话，显示标题、时间、消息数、token 数
- **一键切换**：加载任意历史会话，恢复完整上下文（包括音频）
- **自动保存**：有消息时每 30 秒后台保存

### 词汇记忆系统
- **自动提取**：AI 从对话中识别适合你水平的关键词汇（可关闭）
- **遗忘曲线复习**：基于 SuperMemo 2 算法，智能安排复习时间（10分钟 → 1天 → 3天 → …）
- **掌握度追踪**：5 级评估系统，记录复习次数和成功率
- **学习统计**：总词汇量、待复习数、成功率、连续学习天数
- **存储优化**：数据存放在外部缓存目录，支持自动备份
- 详见 `VOCABULARY_MODULE.md`

### 自动更新
- **自动检查**：启动时静默检查 GitHub Releases（每 24 小时最多一次），发现新版本弹窗提示
- **一键更新**：显示更新日志，下载 APK（带进度条），直接拉起系统安装器
- **权限引导**：未授权「安装未知应用」时引导到系统设置，授权返回后自动继续安装
- **手动检查**：设置页 → About → Check for updates
- 设置中可关闭自动检查（Auto check for updates）

---

## 怎么编译

### 方案 A：GitHub Actions（不用装环境）
`.github/workflows/build.yml` 已经配好了。推到 GitHub 后进 Actions 页面，跑 "Build APK"，从 artifacts 下载 debug APK。

```bash
git remote add origin <你的仓库地址>
git push -u origin main
```

### 方案 B：本地装环境
需要 JDK 17 + Android SDK，加起来大概 2-3 GB。

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

---

## 快速开始

### 首次配置
1. 安装 APK，授予麦克风权限
2. 首次打开会进入设置页（必须先配置 API）
3. 点击「批量导入」粘贴 API 配置，或点「Use SiliconFlow defaults」快速配置
4. 填写 API Key，点「Fetch available models」选择模型
5. 返回聊天页开始练习

### 典型使用流程
```
[启动] → [选择场景] → [按住麦克风说话] → [AI 语音回复]
       ↓
[点击词汇本📖] → [复习单词] → [标记掌握度]
       ↓
[点击历史图标] → [保存会话] → [下次继续]
```

### 进阶技巧
- **切换回复方式**：键盘上方 chip 切换 Text / Voice / Both，随时调整
- **查看链路**：顶栏显示当前使用的音频链路（如 `model audio-in · TTS: server`）
- **监控 token**：顶栏颜色指示使用率，点击查看详情和手动压缩
- **保存配置方案**：批量导入时命名配置，在设置页一键切换

### 硅基流动推荐配置

| 项目 | 值 |
|---|---|
| Base URL | `https://api.siliconflow.cn/v1` |
| 多模态模型 | `Qwen/Qwen2.5-Omni-7B` |
| 模型音色 | `Chelsie` 或 `Ethan` |
| 兜底 ASR | `FunAudioLLM/SenseVoiceSmall` |
| 兜底 TTS | `FunAudioLLM/CosyVoice2-0.5B` |
| TTS 音色 | `FunAudioLLM/CosyVoice2-0.5B:alex` |

TTS 音色格式是 `模型名:音色名`，CosyVoice2 可选 alex / anna / bella / benjamin / charles / claire / david / diana。

---

## 需要你注意的两点

**API key 是明文存的**，放在 SharedPreferences 里没加密。自己用没问题，但别用有大额计费权限的 key。想加密的话可以换 EncryptedSharedPreferences，我可以改。

**默认只允许 HTTPS**。如果你要连局域网里自建的 LLM（比如另一台机器上的 Ollama），得把那个 IP 加到 `app/src/main/res/xml/network_security_config.xml` 里，现在只放通了 localhost 和模拟器宿主 `10.0.2.2`。

---

## 代码结构

```
app/src/main/java/com/echotalk/
├── MainActivity.kt              入口，权限，设置页/聊天页/词汇页导航
├── data/
│   ├── Settings.kt              配置模型 + SharedPreferences 持久化
│   ├── ApiConfig.kt             批量导入，配置方案管理
│   ├── ChatMessage.kt           消息模型
│   ├── ConversationSession.kt   会话元数据
│   └── TokenUsage.kt            Token 使用统计
├── net/
│   ├── Http.kt                  OkHttp 客户端，ApiException
│   ├── LlmClient.kt             chat/completions，SSE 流式，reasoning_effort
│   └── AsrTts.kt                audio/transcriptions + audio/speech
├── audio/
│   ├── WavRecorder.kt           AudioRecord 录音，WAV 封装
│   ├── AudioPlayer.kt           MediaPlayer 播放
│   └── DeviceSpeech.kt          系统 ASR / TTS 兜底
├── context/
│   ├── ContextManager.kt        Token 计数，自动压缩
│   └── SessionManager.kt        会话持久化（JSON + 音频文件）
├── memory/
│   ├── VocabularyManager.kt     词汇数据库，CRUD 操作
│   ├── VocabularyItem.kt        单词数据模型
│   └── ForgettingCurve.kt       SuperMemo 2 算法实现
├── update/
│   ├── UpdateChecker.kt         检查 GitHub Releases、下载 APK、拉起安装器
│   └── PendingUpdateStore.kt    待安装 APK 的持久化与校验
├── prompt/
│   └── PromptBuilder.kt         system prompt、批改 prompt、场景列表
└── ui/
    ├── ChatViewModel.kt         核心调度：能力路由、降级重试、批改、上下文管理
    ├── ChatScreen.kt            聊天界面
    ├── SettingsScreen.kt        设置界面
    ├── BatchImportDialog.kt     批量导入对话框
    ├── ContextUI.kt             Token 监控和压缩 UI
    ├── SessionUI.kt             会话管理 UI
    ├── UpdateUI.kt              更新状态与更新弹窗
    ├── VocabularyScreen.kt      词汇列表和统计
    ├── VocabularyReviewScreen.kt 复习界面
    ├── VocabularyNavigator.kt   词汇模块导航
    └── Theme.kt                 Material 3 主题
```

**技术栈**：
- Kotlin + Jetpack Compose + Material 3
- OkHttp (网络) + Kotlinx Serialization (JSON)
- AudioRecord / MediaPlayer (音频)
- minSdk 26 (Android 8.0)，无 Room / 无 DI 框架

**存储**：
- 配置：SharedPreferences
- 会话：`app/files/sessions/*.json` + 音频文件
- 词汇：`externalCacheDir/vocabulary/words.json`

---

## 相关文档

- **批量导入功能**：`BATCH_IMPORT.md` - 配置方案保存和切换详解
- **上下文管理**：`CONTEXT_MANAGEMENT.md` - Token 监控、自动压缩、思考模式
- **词汇记忆系统**：`VOCABULARY_MODULE.md` - 遗忘曲线、复习机制、数据存储
- **编译指南**：`BUILD_GUIDE.md` - 详细的环境配置和构建步骤
- **快速开始**：`QUICK_START.md` - 从零开始的使用教程
