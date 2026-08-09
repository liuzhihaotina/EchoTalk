# EchoTalk 上下文管理功能

EchoTalk 现在具备完整的上下文管理能力，包括自动检测模型容量、自动压缩、会话管理和多种思考模式支持。

---

## 核心功能

### 1. 自动上下文容量检测

系统会自动识别当前使用模型的上下文窗口大小：

**支持的模型系列：**
- **OpenAI**: GPT-4o (128K), GPT-4 (8K), GPT-3.5 (16K), o1/o3 (200K)
- **Anthropic**: Claude 3/3.5 (200K), Claude 2 (100K)
- **Qwen**: Qwen2.5 (32K), Qwen-Max (8K)
- **DeepSeek**: DeepSeek-V3 (64K), DeepSeek-R1 (64K)
- **Gemini**: Gemini 2.0 (1M), Gemini 1.5 Pro (2M), Flash (1M)
- **Llama**: Llama 3.3 (128K), Llama 3.1 (128K)
- **其他**: Mistral, Yi, Mixtral 等

如果模型未被识别，默认使用保守的 8K 上下文窗口。

你也可以在设置中手动指定上下文窗口大小（设置 `contextWindowSize`）。

---

### 2. Token 计数与显示

#### 实时 Token 监控
- **顶栏指示器**：显示当前使用的 token 数量和百分比
- **颜色警告**：
  - 🟢 正常（< 60%）
  - 🟡 中等（60-80%）
  - 🟠 高（80-90%）
  - 🔴 临界（≥ 90%）

#### Token 使用明细
点击顶栏的 token 指示器可查看详细信息：
- 系统提示词 token 数
- 对话历史 token 数
- 消息总数
- 使用百分比进度条

#### Token 计算方式
- 文本：基于分词估算（英文约 1.3 倍词数）
- 音频：多模态模型中每段音频约 200 tokens
- 系统提示：包含场景、人设、水平等设定

---

### 3. 自动压缩

#### 自动触发
当 token 使用率达到 **80%** 阈值时，系统会自动压缩上下文：
- 保留最新的对话（最相关）
- 尽可能保留首条消息（上下文设定）
- 压缩后降至约 50% 使用率

#### 压缩策略
```kotlin
// 优先保留新消息，移除旧消息
while (token_count > target && messages > 2) {
    remove_oldest_message_except_first()
}
```

#### 配置选项
在 `Settings` 中可调整：
- `enableAutoCompress`: 是否启用自动压缩（默认启用）
- `autoCompressThreshold`: 压缩阈值（默认 0.8 = 80%）

---

### 4. 手动压缩

#### 触发方式
1. 点击顶栏的 token 指示器
2. 在详情卡片中点击 **"Compress Now"** 按钮

#### 使用场景
- 想要清理旧对话但保留最近几轮
- 在达到自动阈值前主动优化
- 模型响应变慢时（上下文过长）

---

### 5. 会话管理

#### 会话列表
点击顶栏的 **历史图标** 可打开会话管理面板：
- 查看所有已保存的对话
- 显示每个会话的标题、时间、消息数和 token 数
- 当前活跃会话会高亮显示

#### 保存会话
1. 点击会话管理面板中的 **保存图标**
2. 输入会话标题
3. 会话会自动保存到本地存储

**自动保存：** 有消息时每 30 秒自动保存一次。

#### 加载会话
在会话列表中点击任意会话即可恢复：
- 加载所有历史消息
- 恢复音频文件（如有）
- 恢复批改反馈

#### 删除会话
点击会话右侧的 **删除图标**：
- 删除消息记录
- 删除关联的音频文件
- 需要确认操作

#### 新建会话
点击 **"+"** 图标或顶栏的 **刷新图标** 开始新对话。

#### 存储位置
- 消息数据：`app/files/sessions/<session_id>.json`
- 音频文件：`app/files/sessions/<session_id>/<message_id>_user.wav`
- 会话元数据：`app/files/sessions_metadata.json`

---

### 6. 多思考模式支持

#### 支持的模型
针对具有推理能力的模型（如 o1, o3, DeepSeek-R1）：

**模式选项：**
- **Normal**: 标准响应，无显式推理
- **Low Thinking**: 快速响应，较少思考
- **Medium Thinking**: 平衡模式
- **High Thinking**: 深度推理，较慢但更准确
- **Extended Thinking**: 最大推理深度（仅限特定模型）

#### 切换方式
如果当前模型支持多种思考模式，顶栏会显示 **思考模式选择器**：
1. 点击当前模式（如 "Medium Thinking"）
2. 从下拉菜单选择新模式
3. 立即生效，下一轮对话使用新模式

#### 技术实现
通过 API 的 `reasoning_effort` 参数控制：
```json
{
  "model": "o1-preview",
  "reasoning_effort": "high",  // low | medium | high
  "messages": [...]
}
```

---

## 使用示例

### 场景 1: 长时间对话
```
[开始对话]
Token 使用: 15% (2K/16K)
↓ [继续对话 20 轮]
Token 使用: 75% (12K/16K) 🟡
↓ [继续对话]
Token 使用: 82% (13.1K/16K) 🟠 [自动压缩触发]
压缩后: 45% (7.2K/16K) ✅
```

### 场景 2: 切换思考模式
```
用户: "帮我分析这个复杂的商业案例"
[切换到 High Thinking 模式]
AI: [经过深度推理] 详细分析...

用户: "简单聊聊天气"
[切换回 Normal 模式]
AI: [快速响应] 今天天气不错...
```

### 场景 3: 会话管理
```
[练习商务英语 30 分钟]
→ 保存为 "商务英语 - 会议讨论"

[第二天]
→ 加载 "商务英语 - 会议讨论"
→ 继续之前的话题
→ 所有历史和音频都恢复
```

---

## API 集成说明

### ChatViewModel 新增方法

```kotlin
// 压缩上下文
suspend fun compressContext()

// 获取模型能力
fun getModelCapability(): ModelCapability

// 获取可用的思考模式
fun getAvailableReasoningModes(): List<ReasoningMode>

// 获取当前思考模式
fun getCurrentReasoningMode(): ReasoningMode

// 会话管理
suspend fun refreshSessions()
suspend fun saveCurrentSession(title: String)
suspend fun loadSession(sessionId: String)
suspend fun deleteSession(sessionId: String)
fun generateSessionTitle(): String
```

### 新增 StateFlow

```kotlin
val tokenUsage: StateFlow<TokenUsage>
val availableSessions: StateFlow<List<ConversationSession>>
val currentSessionId: StateFlow<String>
```

### 设置项扩展

在 `AppSettings` 中新增：
```kotlin
// 上下文管理
val contextWindowSize: Int = 0  // 0 = 自动检测
val autoCompressThreshold: Float = 0.8f
val enableAutoCompress: Boolean = true

// 思考模式
val reasoningMode: String = "normal"
```

---

## UI 组件

### 新增组件
1. **TokenUsageIndicator**: 顶栏紧凑型 token 指示器
2. **TokenUsageCard**: 详细 token 使用卡片
3. **ReasoningModeSelector**: 思考模式下拉选择器
4. **SessionManagerSheet**: 会话管理底部抽屉
5. **SessionItem**: 单个会话卡片

### 集成到 ChatScreen
```kotlin
@Composable
fun ChatScreen(...) {
    // Token 使用状态
    val tokenUsage by vm.tokenUsage.collectAsState()
    
    // 会话列表
    val sessions by vm.availableSessions.collectAsState()
    
    TopAppBar {
        // Token 指示器
        TokenUsageIndicator(tokenUsage) { showDetails = true }
        
        // 思考模式选择器（如果支持）
        ReasoningModeSelector(...)
        
        // 会话管理按钮
        IconButton { showSessionManager = true }
    }
}
```

---

## 性能考虑

### Token 估算性能
- 实时计算，消息变化时触发
- 使用简单分词，避免复杂 NLP
- 典型 100 条消息处理时间 < 5ms

### 会话持久化
- 使用 Kotlin Serialization（JSON）
- 音频文件单独存储，避免 JSON 膨胀
- 异步 I/O，不阻塞 UI

### 自动保存
- 30 秒间隔，后台协程
- 失败不影响用户体验
- 增量更新元数据

---

## 故障排查

### Token 计数不准确
- **原因**: 不同模型分词器差异
- **解决**: 使用估算值，足够触发自动压缩
- **改进**: 可集成 `tiktoken` 等精确分词器

### 压缩后对话不连贯
- **原因**: 移除了关键上下文
- **建议**: 
  - 降低压缩阈值（如 70%）
  - 手动保存重要会话片段
  - 在系统提示中包含更多背景信息

### 会话加载失败
- **检查**: 
  - 文件权限
  - 存储空间
  - JSON 格式是否损坏
- **恢复**: 删除损坏的会话文件重新开始

### 思考模式不生效
- **验证**: 
  - 检查模型是否在 `ModelCapability.detect()` 的支持列表中
  - 查看 API 请求是否包含 `reasoning_effort` 字段
  - 某些提供商可能不支持该参数

---

## 未来增强

### 短期计划
- [ ] 智能压缩：使用摘要替代删除
- [ ] 导出会话为 Markdown/PDF
- [ ] 会话搜索和标签分类
- [ ] Token 消耗统计图表

### 长期计划
- [ ] 云端同步（可选）
- [ ] 多设备会话共享
- [ ] AI 辅助会话整理
- [ ] 精确 token 计数（集成官方分词器）

---

## 代码结构

```
app/src/main/java/com/echotalk/
├── context/
│   ├── ContextManager.kt          # Token 计数和压缩逻辑
│   ├── SessionManager.kt          # 会话持久化
│   ├── ModelCapability.kt         # 模型能力检测
│   └── ReasoningMode.kt           # 思考模式枚举
├── data/
│   ├── TokenUsage.kt              # Token 使用数据类
│   └── ConversationSession.kt    # 会话元数据
├── ui/
│   ├── ChatViewModel.kt           # [已更新] 集成上下文管理
│   ├── ChatScreen.kt              # [已更新] UI 集成
│   ├── ContextUI.kt               # 上下文管理 UI 组件
│   └── SessionUI.kt               # 会话管理 UI 组件
└── net/
    └── LlmClient.kt               # [已更新] 支持 reasoning_effort
```

---

## 依赖更新

在 `app/build.gradle.kts` 中已添加：
```kotlin
plugins {
    id("org.jetbrains.kotlin.plugin.serialization") version "1.9.22"
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.2")
}
```

---

## 总结

现在 EchoTalk 具备了企业级的上下文管理能力：

✅ **自动检测** 模型上下文容量  
✅ **实时监控** Token 使用情况  
✅ **自动压缩** 防止上下文溢出  
✅ **手动控制** 灵活的压缩时机  
✅ **会话管理** 保存/加载/删除多个对话  
✅ **思考模式** 支持推理模型的强度调节  
✅ **持久化** 本地存储，包含音频  

所有功能开箱即用，无需额外配置！
