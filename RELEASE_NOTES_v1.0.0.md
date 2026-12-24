# EchoTalk v1.0.0 - 首个完整版本

## 📱 下载

- **APK 文件名**: `EchoTalk-v1.0.0.apk`
- **文件大小**: ~19 MB
- **最低系统要求**: Android 8.0 (API 26) 及以上

## ✨ 功能特性

### 🎯 核心功能
- **多模态音频对话**：支持 Qwen-Omni、GPT-4o-audio 等多模态模型，可直接语音输入输出
- **智能降级机制**：自动检测模型能力，失败时自动降级到 ASR/TTS
- **灵活配置**：支持文字/语音/混合三种回复模式，随时切换

### ⚙️ 配置管理
- **批量导入**：一次性配置多个 API 服务商
- **配置方案**：保存完整配置并一键切换（如"日常"、"工作"）
- **智能分类**：自动识别主对话/ASR/TTS 模型
- **能力检测**：运行时自动学习模型音频能力

### 🧠 上下文管理
- **自动检测**：识别 100+ 种模型的上下文窗口（GPT-4o 128K、Claude 200K、Gemini 2M 等）
- **实时监控**：顶栏显示 token 使用率，颜色预警
- **自动压缩**：达到 80% 阈值时自动清理旧消息
- **手动控制**：点击查看详情并主动压缩

### 💾 会话管理
- **持久化存储**：对话历史和音频文件自动保存
- **会话列表**：查看所有历史对话（标题、时间、消息数、token 数）
- **一键恢复**：加载任意历史会话，恢复完整上下文
- **自动保存**：有消息时每 30 秒后台保存

### 📚 词汇记忆系统
- **自动提取**：AI 从对话中识别适合你水平的关键词汇
- **遗忘曲线**：基于 SuperMemo 2 算法，智能复习（10分钟 → 1天 → 3天 → ...）
- **掌握度追踪**：5 级评估 + 复习统计
- **学习统计**：词汇量、待复习数、成功率、连续天数

### 🎓 练习辅助
- **12 种场景**：咖啡店、面试、机场、餐厅、医院等预设场景
- **水平适配**：初级/中级/高级，影响词汇难度和纠错力度
- **Coach 批改**：独立分析你的表达，卡片显示（避免语音朗读）
- **思考模式**：支持 o1/o3/DeepSeek-R1 推理模型的强度调节

## 🛠️ 技术栈

- **语言**: Kotlin
- **UI**: Jetpack Compose + Material 3
- **网络**: OkHttp + Server-Sent Events (SSE)
- **序列化**: Kotlinx Serialization
- **音频**: AudioRecord / MediaPlayer
- **最低 SDK**: 26 (Android 8.0)
- **目标 SDK**: 35 (Android 15)

## 📦 安装说明

1. 下载 `EchoTalk-v1.0.0.apk`
2. 在 Android 设备上安装（需允许"未知来源"）
3. 授予麦克风权限
4. 首次启动会进入设置页，配置 API
5. 点击"批量导入"或"Use SiliconFlow defaults"快速配置
6. 返回聊天页开始练习

## 🔧 推荐配置（硅基流动）

| 项目 | 值 |
|---|---|
| Base URL | `https://api.siliconflow.cn/v1` |
| 多模态模型 | `Qwen/Qwen2.5-Omni-7B` |
| 模型音色 | `Chelsie` 或 `Ethan` |
| 兜底 ASR | `FunAudioLLM/SenseVoiceSmall` |
| 兜底 TTS | `FunAudioLLM/CosyVoice2-0.5B` |
| TTS 音色 | `FunAudioLLM/CosyVoice2-0.5B:alex` |

## ⚠️ 注意事项

- **API Key 安全**：存储在 SharedPreferences（明文），建议使用限额较小的 key
- **网络要求**：默认仅允许 HTTPS，局域网自建服务需修改 `network_security_config.xml`
- **存储占用**：
  - 会话数据：`app/files/sessions/`
  - 词汇数据：`externalCacheDir/vocabulary/` (~50-100 KB / 100 词)
  - 音频文件：每条录音约 50-200 KB

## 📖 相关文档

- **README.md**: 项目概览和快速开始
- **BATCH_IMPORT.md**: 批量导入和配置管理详解
- **CONTEXT_MANAGEMENT.md**: 上下文管理和思考模式
- **VOCABULARY_MODULE.md**: 词汇记忆系统详解
- **BUILD_GUIDE.md**: 编译和构建指南

## 🐛 已知问题

- 词汇自动提取功能会额外消耗一次 API 调用（可在设置中关闭）
- Token 计数为估算值，不同模型的分词器会有差异
- 部分设备上首次录音可能需要重启应用以生效

## 🔜 未来计划

- 导出会话为 Markdown/PDF
- 词汇云同步（可选）
- 发音评分功能
- 更多练习场景
- 学习统计图表

## 💬 反馈与支持

- **Issues**: https://github.com/liuzhihaotina/EchoTalk/issues
- **讨论**: https://github.com/liuzhihaotina/EchoTalk/discussions

---

**发布日期**: 2025-01-09  
**Git Tag**: v1.0.0  
**Commit**: d4117c7
