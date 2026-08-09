# 记忆模块 - 快速开始指南

## 🎯 功能概览

EchoTalk 现在包含智能词汇学习系统，可以：
- ✅ 自动从对话中提取关键词汇
- ✅ 使用科学的遗忘曲线算法安排复习
- ✅ 追踪学习进度和掌握度
- ✅ 数据存储在外部缓存，不占用应用内部空间

## 🚀 快速开始

### 1️⃣ 启用词汇功能

打开应用 → 设置 ⚙️ → 向下滚动到 **"Vocabulary Learning"** 部分：

```
✓ Enable vocabulary tracking          [开启]
✓ Auto-extract vocabulary             [开启] - 可选，会增加 API 调用
  Daily review limit                   [20] - 默认即可
✓ Review reminders                     [开启] - 未来功能
```

### 2️⃣ 开始对话

正常使用 EchoTalk 进行英语对话，AI 会自动识别并保存重要单词。

**示例对话**：
```
You: I want to improve my vocabulary
Assistant: That's great! Building vocabulary is essential...

→ 自动提取: "essential", "improve", "vocabulary"
```

### 3️⃣ 查看词汇

点击聊天界面顶部的 📖 (Book) 图标：

```
┌─────────────────────────────────────┐
│  Learning Progress                   │
│  New: 5  Learning: 12  Mastered: 3  │
│  To Review: 8                        │
│  [Review Button]                     │
├─────────────────────────────────────┤
│  Storage Usage: 52.3 KB             │
│  📂 /Android/data/.../vocabulary/   │
├─────────────────────────────────────┤
│  Words to Review (8)                │
│  • essential  ★★★☆☆  [需要复习]    │
│  • improve    ★★☆☆☆  [需要复习]    │
│  ...                                 │
└─────────────────────────────────────┘
```

### 4️⃣ 复习单词

点击 **"Review"** 按钮开始复习：

```
┌─────────────────────────────────────┐
│  Review 1 / 8                        │
├─────────────────────────────────────┤
│                                      │
│          essential                   │
│                                      │
│  "Building vocabulary is essential"  │
│                                      │
│  [Show Answer]                       │
└─────────────────────────────────────┘

↓ 点击 "Show Answer"

┌─────────────────────────────────────┐
│          essential                   │
│                                      │
│  Translation: 必要的，重要的          │
│  Definition: Absolutely necessary    │
│  Example: Water is essential...     │
│                                      │
│  Did you remember?                   │
│  [No ✗]        [Yes ✓]              │
└─────────────────────────────────────┘
```

**选择结果**：
- ✅ **Yes**: 下次复习时间延长（如：3天后）
- ❌ **No**: 下次复习时间缩短（如：12小时后）

### 5️⃣ 手动添加单词

点击右上角 ➕ 图标手动添加：

```
Word *:         confidence
Translation:    信心，自信
Definition:     The feeling of being certain
Example:        She spoke with confidence
```

## 📊 理解统计信息

### 学习进度
- **New (新词)**: 刚添加，还未复习
- **Learning (学习中)**: 正在学习，掌握度 1-4 级
- **Mastered (已掌握)**: 5级 + 8次复习 + 90%成功率

### 复习指标
- **Reviews**: 复习次数
- **Success Rate**: 正确率
- **Next Review**: 下次复习时间
  - "Now": 需要立即复习
  - "in X days": X天后复习

### 掌握度等级
```
☆☆☆☆☆  Level 0 (新词)        → 10分钟后首次复习
★☆☆☆☆  Level 1              → 1天后
★★☆☆☆  Level 2              → 3天后
★★★☆☆  Level 3              → 7天后
★★★★☆  Level 4              → 15天后
★★★★★  Level 5 (已掌握)      → 30天后
```

## 🗂️ 数据存储位置

### Android 设备路径
```
/storage/emulated/0/Android/data/com.echotalk/cache/vocabulary/
├── words.json           # 你的词汇库
├── reviews.json         # 复习历史
└── backup/              # 自动备份（最近5份）
```

### 查看存储信息
词汇界面 → 点击 **"Storage Usage"** 卡片展开：
```
✓ Vocabulary: 45.2 KB
  /storage/.../vocabulary/words.json
  
✓ Reviews: 5.8 KB  
  /storage/.../vocabulary/reviews.json
  
✓ Backups: 1.2 KB
  /storage/.../vocabulary/backup/
```

### 备份你的数据
使用文件管理器复制整个 `vocabulary` 文件夹即可。

## 💡 使用技巧

### 高效学习
1. **每天复习**: 坚持每天复习待复习的单词
2. **诚实作答**: 不确定就选"No"，这样会更快掌握
3. **利用上下文**: 注意单词的使用场景
4. **适量添加**: 建议每天新增 5-10 个单词

### 自定义设置
1. **关闭自动提取**: 如果觉得提取不准确或想节省 API
2. **调整复习上限**: 根据你的时间调整每日复习数量
3. **手动标记掌握**: 对于已经很熟悉的单词，可以直接标记为已掌握

### 查看单词详情
点击任意单词查看：
- 完整定义和例句
- 学习统计（复习次数、成功率）
- 下次复习时间
- 可标记为已掌握或移除

## ⚠️ 注意事项

### API 成本
- 自动提取词汇每轮对话增加 **1次 API 调用**（约500 tokens）
- 如果预算有限，可以在设置中关闭自动提取，改为手动添加

### 数据安全
- 数据存储在外部缓存目录
- **卸载应用会删除所有数据**
- 建议定期备份重要词汇

### 性能优化
- 建议词汇量控制在 500 个以内以保持流畅
- 每次复习 20-30 个单词为宜
- 系统会自动清理旧的复习历史

## 🔧 故障排除

### Q: 没有自动提取单词？
A: 检查设置中 "Auto-extract vocabulary" 是否开启

### Q: 看不到词汇按钮？
A: 确保已更新到最新版本，并且设置中已启用 "Enable vocabulary tracking"

### Q: 存储路径显示错误？
A: 部分设备可能使用不同的路径格式，但功能正常

### Q: 想清空所有单词？
A: 进入文件管理器删除 `vocabulary` 目录，或卸载重装应用

## 📈 学习建议

### 初学者 (Beginner)
- 每天新增 3-5 个单词
- 每天复习 10-15 个单词
- 重点关注基础词汇

### 中级 (Intermediate)
- 每天新增 5-10 个单词
- 每天复习 20-30 个单词
- 关注常用表达和习语

### 高级 (Advanced)
- 每天新增 10-15 个单词
- 每天复习 30-50 个单词
- 关注专业词汇和地道表达

## 🎓 学习效果预期

遵循以上建议，你可以期待：

- **1个月**: 掌握 50-100 个新词
- **3个月**: 掌握 200-300 个新词
- **6个月**: 掌握 500-600 个新词
- **1年**: 掌握 1000+ 个新词

关键是**坚持每天复习**和**诚实评估**自己的掌握情况！

## 🆘 需要帮助？

查看详细文档：
- `VOCABULARY_MODULE.md` - 完整功能说明
- `IMPLEMENTATION_SUMMARY.md` - 技术实现细节

祝学习愉快！🎉
