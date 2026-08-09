# EchoTalk 上下文管理功能 - 快速开始

## 🎯 核心功能一览

现在 EchoTalk 拥有以下企业级上下文管理能力：

1. ⚡ **自动检测模型容量** - 支持 30+ 模型系列
2. 📊 **实时 Token 监控** - 顶栏彩色指示器
3. 🔄 **自动压缩** - 80% 阈值自动触发
4. 💾 **会话管理** - 保存/加载/删除多个对话
5. 🧠 **思考模式切换** - 支持 o1/o3/DeepSeek-R1
6. 🎙️ **音频持久化** - 会话包含完整录音

---

## 🚀 立即体验

### 1. 编译项目

```bash
# 确保已安装 JDK 17 和 Android SDK
./gradlew assembleDebug
```

新增依赖会自动下载：
- `kotlinx-serialization-json:1.6.2`
- Kotlin Serialization 插件

### 2. 安装到设备

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

### 3. 首次使用

启动 App 后，你会立即看到：

**顶栏新增元素：**
- 🟢 Token 使用指示器（如：`15% (2K/16K)`）
- 🧠 思考模式选择器（如果模型支持）
- 📜 历史记录按钮

---

## 📱 界面导航

### 主界面（ChatScreen）

```
┌─────────────────────────────────────┐
│ EchoTalk                [🟢15%][🧠][📜][⚙️] │  ← 顶栏
├─────────────────────────────────────┤
│ Scenario: Coffee Shop               │  ← 场景栏
├─────────────────────────────────────┤
│                                     │
│  对话消息列表                         │  ← 消息区
│  [用户消息]                          │
│  [AI 回复]                           │
│                                     │
├─────────────────────────────────────┤
│ [错误提示栏] (如有)                   │
├─────────────────────────────────────┤
│ [Text] [Voice] [Both]  [发送] [🎤]  │  ← 输入栏
└─────────────────────────────────────┘
```

### Token 指示器状态

| 使用率 | 颜色 | 显示 | 说明 |
|-------|-----|------|------|
| < 60% | 🟢 绿色 | `15% (2K/16K)` | 正常 |
| 60-80% | 🟡 黄色 | `72% (11.5K/16K)` | 中等 |
| 80-90% | 🟠 橙色 | `85% (13.6K/16K)` | 高（即将压缩）|
| ≥ 90% | 🔴 红色 | `92% (14.7K/16K)` | 临界 |

点击指示器 → 弹出详细信息卡片

---

## 🎮 功能演示

### 演示 1: 自动压缩

```
1. 开始新对话
   Token: 🟢 5% (800/16K)

2. 持续对话 20 轮
   Token: 🟡 75% (12K/16K)

3. 继续对话...
   Token: 🟠 82% (13.1K/16K)
   
4. [自动触发压缩]
   📢 状态栏显示: "Context compressed to 8 messages"
   Token: 🟢 45% (7.2K/16K) ✅
```

### 演示 2: 手动压缩

```
1. 点击顶栏的 Token 指示器
   → 弹出详情卡片

2. 查看明细:
   System Prompt: 150 tokens
   Conversation: 6,800 tokens
   Messages: 25
   ───────────────────────
   Total: 6,950 / 16,000 (43%)

3. 点击 [Compress Now]
   → 压缩至约 50% 使用率
```

### 演示 3: 会话管理

```
1. 点击顶栏的 📜 历史按钮
   → 打开会话管理面板

2. 点击 💾 保存按钮
   → 输入标题: "商务英语练习 - 第一次"
   → 确认保存

3. 开始新对话 (刷新按钮)
   → 清空当前对话

4. 再次打开历史
   → 点击之前的会话
   → 所有消息和音频恢复 ✅
```

### 演示 4: 思考模式切换

**前提：** 使用支持推理的模型（o1, o3, DeepSeek-R1）

```
1. 顶栏会显示思考模式选择器
   当前: [🧠 Medium Thinking ▼]

2. 点击选择器
   ┌─────────────────────┐
   │ ✓ Normal            │ ← 标准模式
   │   Low Thinking      │ ← 快速模式
   │ ✓ Medium Thinking   │ ← 当前选中
   │   High Thinking     │ ← 深度推理
   │   Extended Thinking │ ← 最大推理
   └─────────────────────┘

3. 选择 "High Thinking"
   → 下一轮对话使用深度推理
```

---

## ⚙️ 设置选项

进入设置页面（⚙️ 图标），在底部找到上下文管理选项：

### 建议配置

```kotlin
// 基础配置（保持默认即可）
Context Window Size: 0 (Auto-detect)
Auto-Compress Threshold: 80%
Enable Auto-Compress: ✓

// 高级配置
Reasoning Mode: Medium Thinking (如果模型支持)
```

### 自定义场景

**场景 1: 短对话练习**
```
Auto-Compress Threshold: 90%  // 更宽松
Enable Auto-Compress: ✓
```

**场景 2: 长对话深度讨论**
```
Auto-Compress Threshold: 70%  // 更积极压缩
Enable Auto-Compress: ✓
Reasoning Mode: High Thinking  // 深度推理
```

**场景 3: 快速问答**
```
Auto-Compress Threshold: 80%
Reasoning Mode: Low Thinking  // 快速响应
```

---

## 📂 数据存储位置

会话数据保存在应用私有目录：

```
/data/data/com.echotalk/files/
├── sessions/
│   ├── <session_id_1>/
│   │   ├── <msg_id_1>_user.wav
│   │   ├── <msg_id_1>_assistant.wav
│   │   └── ...
│   ├── <session_id_2>/
│   │   └── ...
│   ├── <session_id_1>.json  ← 消息数据
│   └── <session_id_2>.json
└── sessions_metadata.json    ← 会话列表
```

**卸载应用会删除所有数据！** 如需备份，可考虑：
- 导出功能（未来版本）
- 使用 `adb pull` 手动备份

---

## 🔍 常见问题

### Q1: Token 数量不精确？
**A:** 使用的是估算算法，误差 ±20%。足够触发自动压缩，如需精确计数可考虑集成 `tiktoken`。

### Q2: 压缩后对话不连贯？
**A:** 
- 降低压缩阈值（70% 而非 80%）
- 在系统提示中包含更多背景
- 手动保存重要会话片段

### Q3: 会话保存失败？
**A:** 检查：
- 存储权限
- 可用空间（每个会话约 1-5MB）
- 日志中的错误信息

### Q4: 思考模式选择器不显示？
**A:** 当前模型不支持多思考模式。支持的模型：
- OpenAI: o1, o3 系列
- DeepSeek: DeepSeek-R1
- 其他具有 `reasoning_effort` 参数的模型

### Q5: 自动保存频率？
**A:** 每 30 秒保存一次（有消息时）。也可以手动保存并指定标题。

---

## 🛠️ 开发者接口

### 在自己的代码中使用

```kotlin
// 获取 ViewModel
val viewModel: ChatViewModel = viewModel()

// 监听 Token 使用情况
val tokenUsage by viewModel.tokenUsage.collectAsState()
Log.d(TAG, "Token usage: ${tokenUsage.formatUsage()}")

// 手动压缩
scope.launch {
    viewModel.compressContext()
}

// 保存会话
scope.launch {
    viewModel.saveCurrentSession("我的会话标题")
}

// 加载会话
scope.launch {
    viewModel.loadSession(sessionId)
}

// 切换思考模式
viewModel.updateSettings { settings ->
    settings.copy(reasoningMode = "high")
}
```

---

## 📊 监控和调试

### 查看日志

```bash
# 过滤上下文管理相关日志
adb logcat | grep -E "(ContextManager|SessionManager|ChatViewModel)"

# 关键日志示例
I/ContextManager: Compressed from 25 to 12 messages, 13500 -> 6800 tokens
I/SessionManager: Saved session abc123 with 18 messages
I/ChatViewModel: Token usage: 6800/16000 (42%)
```

### 常用命令

```bash
# 查看保存的会话
adb shell ls -lh /data/data/com.echotalk/files/sessions/

# 查看会话元数据
adb shell cat /data/data/com.echotalk/files/sessions_metadata.json

# 清除所有会话（测试用）
adb shell rm -rf /data/data/com.echotalk/files/sessions/
```

---

## 🎓 最佳实践

### 1. 长期对话场景
```
✓ 启用自动压缩 (80%)
✓ 定期手动保存重要节点
✓ 使用描述性标题
✓ 适时开始新会话
```

### 2. 教学/练习场景
```
✓ 为每次练习创建新会话
✓ 使用场景名称作为标题
✓ 定期回顾历史会话
✓ 删除不需要的旧会话
```

### 3. 推理任务
```
✓ 复杂问题: High Thinking
✓ 简单问答: Low/Normal
✓ 平衡模式: Medium Thinking
✓ 监控 Token 使用（推理消耗更多）
```

---

## 📚 相关文档

- **[CONTEXT_MANAGEMENT.md](./CONTEXT_MANAGEMENT.md)** - 完整功能文档
- **[IMPLEMENTATION_SUMMARY.md](./IMPLEMENTATION_SUMMARY.md)** - 技术实现总结
- **[README.md](./README.md)** - 项目主文档

---

## 🎉 开始使用

现在就编译并运行 EchoTalk，体验专业级的上下文管理功能！

```bash
./gradlew assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk
```

所有功能开箱即用，无需额外配置。

Have fun! 🚀
