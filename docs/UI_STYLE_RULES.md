# Drawork 手机端 UI 与视觉规范（强制守则）

本规范沉淀自 PLK110（Android 17 / ColorOS，`1272×2772`，顶部挖孔 inset `141px`）真机逐屏验收中发现的真实问题。**所有新增页面、弹窗、抽屉、卡片与动效改动必须遵守以下 6 条底线，严禁回退。**

---

## 1. Dialog / Sheet 全屏沉浸与挖孔适配规则
- **禁止**使用默认未配置窗口参数的 `Dialog` / `AlertDialog`（在 Android 17 / ColorOS 上会出现窗口从 `y=141px` 起算、底部被裁切、顶部遮罩断层以及灰黑底幕问题）。
- 所有弹窗与底部抽屉的 `SideEffect` **必须**统一调用 `configureFullBleedDialogWindow(win)`（位于 `DraMotion.kt`），一次性完整配置：
  - `win.addFlags(FLAG_LAYOUT_IN_SCREEN or FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)`
  - `win.setLayout(MATCH_PARENT, MATCH_PARENT)` + `win.setGravity(Gravity.FILL)`
  - `win.setSoftInputMode(SOFT_INPUT_ADJUST_RESIZE)`
  - `WindowCompat.setDecorFitsSystemWindows(win, false)`
  - `API >= R` 时 **必须** `lp.fitInsetsTypes = 0`、`lp.fitInsetsSides = 0`、`lp.layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`（仅设 `SHORT_EDGES` 而不清 `fitInsetsTypes` 在 Android 17 / ColorOS 上仍会导致 `parent=[0,141][1272,2772]`，把底部整整 `141px` / `~40dp` 内容裁出屏幕！）。
  - `win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))`、`win.setDimAmount(0f)` 并清除 `FLAG_DIM_BEHIND`
- 遮罩层保持 `fillMaxSize()` 铺满挖孔区与导航栏；`.imePadding()` 与安全区留白只加在内容卡片上。
- 底部抽屉最大高度控制在屏幕高度 `0.82f` 以内，内部滚动区底部至少保留 `navigationBarsPadding() + 24.dp`，确保「删除」「确认」等末尾按钮完整位于手势条上方。

## 2. 统一 Porcelain & Obsidian 毛玻璃 Toast / 通知规则
- **严禁**在浅色模式下硬编码黑底条或深色常量（如 `0xFF101319`、`0xFF1C202A`、`0xFF14181F`、`sk.band`、`Color.Black.copy(alpha > 0.4f)`）。
- 顶部 `DruleInAppToast` 与底部 `toastMessage` 胶囊必须统一读取当前皮肤 token：
  - 背景：`skin.surfaceSolid.copy(alpha = 0.95f..0.96f)`
  - 边框：极细玻璃高光描边（`glassRimTop/Bottom` 或 `skin.hair`）
  - 文字与阴影：`skin.ink` / `skin.sub` / `skin.shadowTint`
  - 退场动画期间保留上一条文案，避免淡出闪空。

## 3. 全应用统一弹簧动效规则
- 所有底部抽屉、居中确认框、详情页、导入导出面板与子编辑弹层**必须**统一复用 `DraMotion.kt` 中的 `DraSpringSheet` / `DraSpringDialog` / `AnimatedVisibility` / `DraAnimatedRowEnter`。
- **严禁**使用裸 `if (visible) Box(...)` 硬切入场/退场，且关闭弹层时需保留 `lastSelected*` 快照直至退场动画结束。
- `LocalLifecycleOwner` 统一从 `androidx.lifecycle.compose.LocalLifecycleOwner` 导入，禁止使用已废弃的 `androidx.compose.ui.platform.LocalLifecycleOwner`。

## 4. 柔和视觉层级、开关与分组卡片规范
- **禁用粗黑选中框描边**：禁止使用 `BorderStroke(>= 1.2.dp, skin.ink)` 作为卡片选中态，统一改用柔和背景分层（`skin.activeRow` 或 `skin.glassInset`）+ `0.5.dp`～`0.6.dp` `skin.hair` 细分割线。
- **禁用未换肤默认大号 Material3 `Switch`**：必须使用与 `skin.ink` / `skin.surfaceSolid` / `skin.glassInset` / `skin.hair` 绑定的紧凑样式开关（如 `DraSoftSwitch`）。
- **统一分组与按钮语法**：
  - 详情页/设置页信息组统一 `RoundedCornerShape(18.dp)` + `skin.glassInset`，无厚重外框，行间 `0.5.dp` `skin.hair`。
  - 操作按钮统一全圆角胶囊（`height = 46.dp`, `RoundedCornerShape(99.dp)`）：主按钮 `skin.btn` / `skin.on`，次按钮 `skin.glassInset` / `skin.ink`，危险操作使用克制的 `skin.bad` 文本。

## 5. 图标、3D 角色与状态隐私规范
- **禁止重复自定义描边 SVG**：所有功能入口与状态徽章在 `Icons.kt`（`Lu.*`）中使用语义独立、统一线宽（`1.95f` 圆头）的图标。三档权限（只读 / 工作区写 / 完全访问）必须各自使用独立 SVG。
- **主角色与舞台全程高清 3D**：Drule 头部与控制中心舞台始终启用 3D（`640px` / `1080px`、`30fps`、`image/webp` 高质量、`FilterQuality.High`），不提供降级为 2D 的开关；聊天消息左侧小头像使用无透视畸变的高清正脸静态肖像（`showShadow = false`）。
- **顶部工作状态零泄漏**：Drule 顶部状态胶囊及动态岛文案**严禁**透出任何底层后端或模型名（如 `Codex`、`DSH`、`Antigravity`、`Agy`、`Gemini`、`GPT`、`DeepSeek`、`OpenAI`、`BYOK` 等），统一映射为自然双语短语（如 `思考中/Thinking`、`查资料中/Searching`、`读取文件中/Reading`、`处理任务中/Working`、`整理结果中/Composing`）。

## 6. 真实数据、中英双语与真机验收规范
- **真实数据，零假数据，权限与审批严格分层**：「批准记录 / Approvals」标签页**仅**记录 AI 触发的敏感操作、域名访问、群聊外发与删除确认决定（`ds.approvals` + `SentinelGateCard`）；严禁把手机系统权限（通知读取、日历、精确闹钟、电池无限制）或后端桥接列表塞进「批准记录」，系统权限统一收口在右上角「权限」弹层内。无历史审批时展示克制的空状态并引导点右上角「权限」。
- **状态诚实**：运行历史等结果圆点严格反映真实 `ok` 与真实失败原因，不得把失败/超时文案粉饰为成功绿灯。
- **100% 中英双语零串语**：中文界面不混入英文模板词（产品专有名词除外），英文界面不泄漏中文标题、表头或错误提示；`SOUL.md` / `USER.md` / `MEMORY.md` / `GOALS.md` 与导入导出文档同样严格区分语言。
- **真机截图逐屏验收**：每次 UI/样式改动在合入前，必须至少在真机浅色 + 深色主题下截图检查挖孔区、底部手势条、弹窗遮罩、开关比例、Toast 配色与双语文案。

---

## 提交前自查清单
- [ ] 无 `AlertDialog(` / 裸 `ControlBottomSheet(` / 未配全屏窗口参数的 `Dialog(`
- [ ] 无 `0xFF101319` / `0xFF1C202A` / `0xFF14181F` / `sk.band` 浅色黑条
- [ ] 无 `BorderStroke(>= 1.2.dp, skin.ink)` 粗黑框与未换肤默认 `Switch(`
- [ ] 无 `androidx.compose.ui.platform.LocalLifecycleOwner`
- [ ] 无 `live3dEnabled` 降级分支，无状态栏后端/模型名泄漏
- [ ] 新增文案均已中英双语对齐，无硬编码假数据
