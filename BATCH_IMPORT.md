# 批量导入 API 配置

## 功能说明

批量导入功能允许你：
1. 一次性粘贴多个 API 服务商（Base URL + API Key）
2. APP 自动从每个服务商获取可用模型列表
3. 智能分类模型（主对话 / 语音识别 / 语音合成）
4. 可视化选择模型组合
5. **保存为配置方案**，随时一键切换

---

## 基本使用

### 步骤 1: 粘贴配置

打开设置 → 点击"批量导入"，粘贴以下格式：

```
# DeepSeek
https://api.deepseek.com/v1
sk-your-deepseek-key

# 硅基流动
https://api.siliconflow.cn/v1
sk-your-siliconflow-key
```

**支持的格式**：
- 三行格式（如上）
- 一行格式：`https://api.deepseek.com/v1  sk-xxx`
- 逗号分隔：`https://api.openai.com/v1, sk-xxx`
- JSON 格式：`[{"name":"DeepSeek","baseUrl":"...","apiKey":"..."}]`

### 步骤 2: 获取模型

点击"获取模型"按钮，APP 会：
- 并行请求所有服务商的 `/models` 接口
- 自动过滤无关模型（embeddings、image、video 等）
- 分类为：主对话模型、ASR 模型、TTS 模型

### 步骤 3: 选择组合

从下拉框中选择：
- **主对话模型**（必选）：负责文本推理和对话
- **语音识别**（可选）：原生音频 / 服务器 ASR / 设备本地
- **语音合成**（可选）：原生语音 / 服务器 TTS / 设备本地

### 步骤 4: 保存方案

输入配置名称（可选，如"日常使用"、"工作配置"），点击"应用配置"。

**自动保存**：
- 完整的模型组合（主对话 + ASR + TTS）
- API 密钥和端点信息
- 下次可以一键切换

---

## 快速切换

保存后，设置界面会显示：

```
┌────────────────────────────────────┐
│ 已保存的配置方案 (点击切换)        │
├────────────────────────────────────┤
│ ✓ DeepSeek · deepseek-chat         │ ← 当前使用
│   硅基流动 · Qwen-Omni             │
│   OpenAI · gpt-4o                  │
└────────────────────────────────────┘
```

**一键切换**：
- 点击"硅基流动 · Qwen-Omni" → 立即切换到该配置
- 包括：Base URL、API Key、模型 ID、ASR/TTS 设置
- 无需重新配置

---

## 智能识别规则

APP 会自动识别模型类型：

| 模型名称包含 | 识别为 |
|------------|--------|
| omni, realtime, audio-preview, gpt-4o-audio | 全模态（音频输入+输出） |
| qwen2-audio, audio-instruct, gemini-2.0-flash-exp | 音频输入 |
| whisper, sensevoice, paraformer | 语音识别 (ASR) |
| cosyvoice, chattts, fish-speech, tts- | 语音合成 (TTS) |

**自动排除**：
- embeddings, rerank (嵌入和重排序模型)
- stable-diffusion, flux (图像生成模型)
- cogvideo (视频生成模型)

---

## 使用场景

### 场景 1: 日常 vs 工作

**配置**：
```
- 日常使用: DeepSeek + 硅基流动音频
- 工作配置: OpenAI GPT-4o + 本地音频
```

**使用**：
- 平时用 DeepSeek（便宜）
- 工作时切换到 GPT-4o（质量高）

### 场景 2: 成本优化

**配置**：
```
- 标准模式: DeepSeek + 硅基流动 ASR/TTS
- 省钱模式: DeepSeek + 设备本地 ASR/TTS
```

**使用**：
- 月初额度充足用标准模式
- 月末额度紧张切换省钱模式

### 场景 3: 多账号轮换

**配置**：
```
- 硅基流动账号1
- 硅基流动账号2
- DeepSeek备用
```

**使用**：
- 账号1额度用完 → 一键切换账号2
- 都用完了 → 切换 DeepSeek

---

## 高级功能

### 原生音频支持

如果主模型支持音频（Qwen-Omni、GPT-4o-audio），ASR/TTS 选择器会显示"原生"选项：

```
语音识别:
○ 原生音频输入 · Qwen/Qwen2.5-Omni-7B
○ SiliconFlow · SenseVoiceSmall
○ 设备本地 (Device)
```

选择"原生"后：
- 无需额外 ASR/TTS 调用
- 延迟更低
- 保留音频的情感和语调

### 混搭不同服务商

例如：
- 主对话：DeepSeek（便宜，推理强）
- ASR：硅基流动 SenseVoice（专业）
- TTS：硅基流动 CosyVoice（音质好）

**优势**：
- 成本优化
- 质量保证
- 灵活组合

---

## 常见问题

### Q: 保存的配置会丢失吗？
A: 不会。保存在 APP 本地，除非卸载 APP。

### Q: 可以保存多少个配置？
A: 理论上无限制，建议 3-5 个常用配置。

### Q: 切换配置后需要重启 APP 吗？
A: 不需要。切换后立即生效。

### Q: 可以修改已保存的配置吗？
A: 可以。点击"批量导入"重新选择模型组合，用相同名称保存会覆盖。

### Q: 配置包含哪些信息？
A: Base URL、API Key、模型 ID、音频能力、ASR/TTS 设置、默认语音等。

### Q: 可以删除某个配置吗？
A: 目前需要重新导入覆盖整个列表。未来可能加入单个删除功能。

---

## 数据安全

- **保存位置**：APP 本地 SharedPreferences
- **是否上传**：不会上传到任何云端
- **是否加密**：明文存储（与手动配置一致）
- **卸载后**：数据会丢失

建议：
- 不要在共享设备上使用
- 避免保存有敏感权限的 API Key

---

## 支持的服务商

### 国内服务商
- 硅基流动 (SiliconFlow)
- DeepSeek
- 智谱 GLM
- 阿里云百炼
- 月之暗面 Kimi
- 字节豆包

### 国际服务商
- OpenAI
- Anthropic Claude（需中转）

**兼容性**：理论上支持所有 OpenAI 兼容 API。

---

## 技术说明

### 数据结构
```kotlin
data class ConfigPreset(
    val id: String,              // 唯一标识符
    val name: String,            // 用户可见名称
    val endpoint: ApiEndpoint,   // 服务商信息
    val modelId: String,         // 模型 ID
    val capability: AudioCapability,  // 音频能力
    val asrProvider: AsrProvider,     // ASR 来源
    val asrEndpoint: ApiEndpoint?,    // ASR 服务商
    val asrModel: String?,            // ASR 模型
    val ttsProvider: TtsProvider,     // TTS 来源
    val ttsEndpoint: ApiEndpoint?,    // TTS 服务商
    val ttsModel: String?,            // TTS 模型
    // ...
)
```

### 保存逻辑
- 每次"应用配置"时自动保存为新方案
- 如果端点+模型ID相同，则更新现有方案
- 否则添加为新方案
- 序列化为 JSON 存储在 SharedPreferences

### 切换逻辑
- 从 JSON 反序列化配置列表
- 点击时调用 `applyingPreset()`
- 一次性更新所有相关设置
- 重置学习标志（learned flags）

---

## 代码文件

- `app/src/main/java/com/echotalk/data/ApiConfig.kt` - 数据模型和解析器
- `app/src/main/java/com/echotalk/data/Settings.kt` - 设置存储
- `app/src/main/java/com/echotalk/ui/BatchImportDialog.kt` - 导入对话框
- `app/src/main/java/com/echotalk/ui/SettingsScreen.kt` - 设置界面

---

## 未来改进方向

- [ ] 单个配置方案的删除功能
- [ ] 配置方案的导出/导入（分享给其他设备）
- [ ] 配置方案的重命名
- [ ] 配置方案的排序
- [ ] 使用统计（哪个方案用得最多）
- [ ] 自动切换（根据时间或网络环境）

---

**版本**: V2.1  
**最后更新**: 2025年
