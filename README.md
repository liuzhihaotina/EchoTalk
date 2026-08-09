# EchoTalk · 英语口语陪练 App

一个安卓端的英语口语练习应用。你自己填 LLM 的 baseurl / API key / model ID，可以说话也可以打字，AI 可以用文字回你、也可以直接说话给你听。

**当前状态：代码已完成，正在测试。** 核心功能（多模态音频、自动降级、语音对话）已实现，批量导入和配置切换功能已添加。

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

n**批量导入与配置管理**（新增）
- 一次性粘贴多个 API 服务商（Base URL + API Key）
- 自动从每个服务商获取可用模型列表（调用 `/models` 接口）
- 智能分类模型：主对话 / 语音识别 / 语音合成
- 保存完整配置方案（包括端点、模型ID、ASR/TTS设置）
- 一键切换不同配置（如"日常使用"、"工作配置"）
- 支持编辑已保存配置（增删服务商、调整模型）
- 详见 `BATCH_IMPORT.md`

**说和听**
- 按住麦克风录音（16kHz 单声道 WAV），松手发送
- 键盘上方一排 chip 切换回复方式：Text / Voice / Both，每轮都能换，不用进设置
- 顶栏实时显示当前链路，比如 `model audio-in · model voice` 或 `ASR: server · TTS: server`，你随时知道走的哪条路
- 可以回放自己的录音（"Hear myself"），练发音的时候挺有用
- ASR 选 `device` 时用手机自带识别，此时没有录音文件可回放，麦克风变成点一下就听、停顿自动结束，界面上会说明

**练习相关**
- 水平（初/中/高）、场景（12 个预设：咖啡店、面试、机场……）、陪练人设，都会拼进 system prompt
- **Coach 批改单独发一次请求**，不跟正文混在一起——否则语音模式下会把批改内容也念出来。批改以可折叠卡片挂在你的消息下面，用你指定的语言解释（默认中文）。代价是每轮多一次请求，设置页里写明了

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

**如果你想让我继续改，建议选方案 B。** 我现在改不了编译错误，因为我看不到编译器输出，只能靠肉眼审查。你说一声我就把环境装上，然后对着真实报错一轮轮修到能跑。

---

## 装好之后怎么配

1. 装 APK，允许麦克风权限
2. 首次打开会直接进设置页（没配 API key 之前进不了聊天页）
3. 点「Use SiliconFlow defaults」一键填好硅基流动的默认值，然后填你的 API key
4. 点「Fetch available models」拉取模型列表，下拉选一个
5. 回到聊天页，按住麦克风说话

硅基流动的推荐配置：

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

## 下一步：建议你先做的

按优先级：

1. **先让它编译通过**（必须）。选上面的方案 A 或 B。这一步没过，其他都是空谈。
2. **真机跑一次多模态链路**。重点验证三件事：模型返回的音频能不能正常播（采样率对不对）、`stream: true` 下音频分片拼得对不对、按住麦克风的手势在你的机型上顺不顺手。
3. **确认硅基流动的实际行为**。我是按 OpenAI 兼容格式写的，但各家在 `modalities` / `audio` 字段上有细微差异。你告诉我实际报错，我改准确。

## 下一步：我建议加的功能（等你确认）

- **对话历史持久化**。现在退出 App 记录就没了，只存在内存里。想留着复习的话我加个本地存储。
- **点词查释义**。长按或点一个单词，弹出释义和例句。对照着口语练比较有用。
- **发音评分**。把你的录音和标准发音比对，给个分数。这个需要额外的服务支持，成本要评估。
- **每日任务 / 连续打卡**。有点游戏化，看你想不想要。
- **把模型能力预设固定下来**。你确定长期用哪个模型之后，我把它的能力写成预设，自动检测就不用猜了。

## 一些我想问你的

1. 你主要在什么场景下用？通勤路上（那要考虑耳机和息屏继续对话）还是在家坐着练？
2. Coach 批改你希望每轮都给，还是只在你说错得比较明显的时候给？现在是每轮都发一次请求，稍微费 token。
3. 语音模式下，AI 的文字要不要默认藏起来？纯听力练习的话藏起来更好，我留了 `hideAssistantTextUntilTapped` 这个字段但还没接到界面上。
4. 需不需要支持中文提问？比如你不会说某个词的时候用中文问「这个怎么说」。

---

## 代码结构

```
app/src/main/java/com/echotalk/
├── MainActivity.kt              入口，权限，设置页/聊天页切换
├── data/
│   ├── Settings.kt              配置模型 + SharedPreferences 持久化 + 能力判定
│   └── ChatMessage.kt           消息模型
├── net/
│   ├── Http.kt                  OkHttp 客户端，ApiException（含音频不支持识别）
│   ├── LlmClient.kt             chat/completions，SSE 流式，base64 音频累积
│   └── AsrTts.kt                audio/transcriptions + audio/speech
├── audio/
│   ├── WavRecorder.kt           AudioRecord 录音，WAV 封装，裸 PCM 检测
│   ├── AudioPlayer.kt           MediaPlayer 播放，错误不崩
│   └── DeviceSpeech.kt          系统 ASR / TTS 兜底
├── prompt/PromptBuilder.kt      system prompt、批改 prompt、场景列表
└── ui/
    ├── ChatViewModel.kt         核心调度：能力路由、降级重试、批改
    ├── ChatScreen.kt            聊天界面
    ├── SettingsScreen.kt        设置界面
    └── Theme.kt                 Material 3 主题
```

技术栈：Kotlin + Jetpack Compose + Material 3 + OkHttp，minSdk 26（Android 8.0），无 Room / 无 DI 框架，依赖尽量少。
