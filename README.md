# EchoTalk · 英语口语陪练 App

一个安卓端的英语口语练习应用。默认用阿里云百炼的实时语音模型 `qwen3.8-omni-flash-realtime`（WebSocket 全双工），你自己在设置里填 API Key 就能开始对话。

**当前状态：精简版，专注英语对话练习。** 核心功能：实时语音对话（默认）、普通多模态对话（兼容其他模型）、模型能力自动降级、对话自动保存、自动更新。

---

## 它是怎么处理"多模态 vs 非多模态"的

App 分三层判断模型有没有音频能力：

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

### 实时语音对话（默认）
默认模型 `qwen3.8-omni-flash-realtime` 走百炼 **Realtime API（WebSocket）**：
- 点聊天页底部「Start realtime conversation」建立会话，之后直接说话，不用按键
- 服务端 VAD 自动判断说话起止（`semantic_vad`），AI 自动回复
- **停顿容忍可调**：设置页 → Realtime voice → Pause tolerance（默认 2.5s，范围 0.5–5s）——想词时停顿不会被当成说完
- **随时打断**：你一开始说话，App 立即停掉正在播的回复，服务端也会取消当前回复
- 全双工音频流：麦克风 16kHz PCM 实时上传，模型语音 24kHz PCM 实时播放
- 双语字幕：你和 AI 说的都会以文字显示在聊天气泡里（服务端转录）
- 音频格式、VAD、转录模型在 `RealtimeClient.kt` 的 `session.update` 里配置

### 语音对话（普通模型，chat/completions）
用于不支持 Realtime API 的模型（如硅基流动的 `Qwen/Qwen2.5-Omni-7B`）：
- 按住麦克风录音（16kHz 单声道 WAV），松手发送
- 键盘上方一排 chip 切换回复方式：Text / Voice / Both，每轮都能换，不用进设置
- 可以回放自己的录音（"Hear myself"），练发音的时候挺有用
- ASR 选 `device` 时用手机自带识别，此时没有录音文件可回放，麦克风变成点一下就听、停顿自动结束，界面上会说明

### 练习辅助
- **场景化练习**：12 个预设场景（咖啡店、面试、机场……）+ 可自定义人设
- **水平适配**：初级 / 中级 / 高级，影响 AI 的词汇难度和纠错力度
- **Coach 批改**：独立请求分析你的表达，以卡片形式显示（避免语音模式下被朗读），可关闭

### 对话自动保存
- 当前对话自动保存到本地，退出 App 再进接着聊
- 顶栏「刷新」按钮开新对话（清空当前对话）

### 自动更新
- **自动检查**：启动时静默检查 GitHub Releases（每 24 小时最多一次），发现新版本弹窗提示
- **一键更新**：显示更新日志，下载 APK（带进度条），直接拉起系统安装器
- **权限引导**：未授权「安装未知应用」时引导到系统设置，授权返回后自动继续安装
- **手动检查**：设置页 → About → Check for updates
- 设置中可关闭自动检查（Auto check for updates）

---

## 怎么编译

### 方案 A：GitHub Actions（不用装环境）
`.github/workflows/build.yml` 已经配好了。推到 GitHub 后进 Actions 页面，跑 "Build APK"，从 artifacts 下载 debug APK。推 `v*` tag 会自动发 Release。

### 方案 B：本地装环境
需要 JDK 17 + Android SDK，加起来大概 2-3 GB。

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk

# 或者手机连电脑（USB 调试）直接安装
./gradlew installDebug
```

---

## 快速开始

### 首次配置
1. 安装 APK，授予麦克风权限
2. 首次打开会进入设置页（必须先配置 API）
3. 默认已填好百炼实时的 Base URL / Model ID / Voice，**只需填你的百炼 API Key**（工作空间 key，`sk-ws-` 开头）
4. 返回聊天页，点底部的「Start realtime conversation」开始说话
5. 想用别的服务：点「硅基流动默认」或手动改 Base URL / Model ID（此时走普通 chat/completions 流程）

### 典型使用流程
```
[启动] → [点 Start realtime conversation] → [直接说话] → [AI 语音回复] → [可随时打断]
        ↓
    [设置里选场景、水平、人设]
```

### 百炼实时默认配置（已内置）

| 项目 | 值 |
|---|---|
| Base URL | `https://ws-lvpecbcqo3dp5bjg.cn-beijing.maas.aliyuncs.com/compatible-mode/v1`（业务空间地址） |
| Model ID | `qwen3.8-omni-flash-realtime` |
| Voice | `Tina`（可选 Tina / Cindy / Raymond / Zane ...） |
| WebSocket | `wss://{host}/api-ws/v1/realtime?model=qwen3.8-omni-flash-realtime`（由 Base URL 自动推导） |

API Key 是自己填的百炼工作空间 key；`qwen3.8-omni-flash-realtime` 必须用绑定业务空间的地址。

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
├── MainActivity.kt              入口，权限，设置页/聊天页切换
├── data/
│   ├── Settings.kt              配置模型 + SharedPreferences 持久化
│   ├── ChatMessage.kt           消息模型
│   └── ChatHistoryStore.kt      当前对话自动保存（JSON）
├── net/
│   ├── Http.kt                  OkHttp 客户端，ApiException
│   ├── LlmClient.kt             chat/completions，SSE 流式
│   ├── RealtimeClient.kt        百炼 Realtime API WebSocket 客户端（VAD/打断/音频流）
│   └── AsrTts.kt                audio/transcriptions + audio/speech
├── audio/
│   ├── WavRecorder.kt           AudioRecord 录音，WAV 封装
│   ├── AudioPlayer.kt           MediaPlayer 播放
│   ├── PcmStreamRecorder.kt     实时对话：16kHz PCM 流式麦克风采集
│   ├── PcmPlayer.kt             实时对话：24kHz PCM 流式播放（支持打断清空）
│   └── DeviceSpeech.kt          系统 ASR / TTS 兜底
├── update/
│   ├── UpdateChecker.kt         检查 GitHub Releases、下载 APK、拉起安装器
│   └── PendingUpdateStore.kt    待安装 APK 的持久化与校验
├── prompt/
│   └── PromptBuilder.kt         system prompt、批改 prompt、场景列表
└── ui/
    ├── ChatViewModel.kt         核心调度：能力路由、降级重试、批改
    ├── ChatScreen.kt            聊天界面
    ├── SettingsScreen.kt        设置界面
    ├── UpdateUI.kt              更新状态与更新弹窗
    └── Theme.kt                 Material 3 主题
```

**技术栈**：
- Kotlin + Jetpack Compose + Material 3
- OkHttp (网络) + JSON (org.json)
- AudioRecord / MediaPlayer (音频)
- minSdk 26 (Android 8.0)，无 Room / 无 DI 框架

**存储**：
- 配置：SharedPreferences
- 当前对话：`app/files/current_chat.json`（仅文本）
