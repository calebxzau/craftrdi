# craftrdi 客户端进展记录
2026-07-14 19:57
## 当前已完成

### Modpack 数据与数据库

- `Modpack` 位于 `client/game`，字段已移除整合包自身的 `version`。
- 保留：UUID、名称、备注、图标 URL、下载 URL、Minecraft 版本和模组加载器。
- UUID 在安装任务执行时生成 UUIDv7，并作为 `craftrdi/mc/versions/{uuid}` 目录名。
- SQLDelight 新增迁移，直接重建 `modpack` 表。
- `name` 使用 SQLite `COLLATE NOCASE UNIQUE`，阻止重复名称。
- `McInstallationStore` 增加响应式 `Flow`，本地 MC 根目录变化时整合包候选列表可重新扫描。

### 本地整合包扫描

扫描每个已发现的 MC 安装目录：

- 只检查 `<mcRoot>/versions` 的直接子目录。
- 必须有与目录同名的 JSON 文件。
- 必须有 `mods` 目录，且直接子级至少存在一个 `.jar` 文件。
- JSON 必须包含 `clientVersion` 和 `mainClass`。
- 支持的主类：
  - `cpw.mods.bootstraplauncher.BootstrapLauncher`
  - `net.minecraft.launchwrapper.Launch`
  - `top.outlands.foundation.boot.Foundation`
- `BootstrapLauncher`：MC 1.21+ 推断为 NeoForge，否则为 Forge。
- `Launch` 推断为 Forge。
- `Foundation` 推断为 Cleanroom。
- 推断出的加载器必须存在于对应 `McVersion.loaderVersions`。
- 不支持的目录不显示，只写日志。

### ModpackInstallScreen

- 页面标题为“安装整合包”。
- 候选按游戏目录分组，分组可展开/收起。
- 分组标题显示游戏目录和候选数量。
- 分组内部使用 `FlowRowV`，卡片不会占满整行。
- 卡片显示 Minecraft 版本图标和整合包名称。
- 悬停 Tooltip 显示 MC 版本、加载器和导入提示。
- 点击整张卡片打开安装对话框，不再有单独安装按钮。
- 对话框支持修改名称、备注和图标 URL；MC 版本与加载器只读。
- 名称和版本的旧设计中，整合包自身版本字段已删除。

### 安装流程

- 名称会 `trim`，不能为空，并检查数据库和活动任务中的重复名称。
- 图标 URL 会发起 GET 请求，要求成功响应且 `Content-Type` 为 `image/*`。
- 图标验证失败时 UI 只显示：`不是一个有效的图标：${url}`。
- 底层 HTTP 状态、Content-Type 或异常信息写入日志，不暴露给 UI。
- 复制前建立固定文件清单并统计文件数量。
- 文件链接会跟随其目标内容；链接循环或无法读取的链接会使任务失败。
- 复制过程使用 `{uuid}.installing` 临时目录。
- 完整复制后移动为最终 UUID 目录，再保存数据库记录。
- 数据库保存失败、取消或复制失败时清理临时目录和未提交的目标目录。
- 应用启动时会删除残留的 `.installing` 目录。

### 全局任务系统

`client/task` 已建立可复用的任务模块：

- `Leaf`、`Sequence`、`Group` 三种任务类型。
- `QUEUED`、`RUNNING`、`CANCELLING`、`DONE`、`FAILED`、`CANCELLED` 状态。
- 最多同时运行 8 个顶层任务，其余排队。
- 支持 dedupe key、取消、移除、清理已结束任务和关闭等待。
- 进度使用结构化数据：当前阶段、当前文件、已完成数量和总数量。
- UI 可显示类似 `111/2345（4.7%）` 的进度。
- 高频进度更新做节流。
- 任务异常完整堆栈写日志，UI 只显示简短错误。
- 修复了“任务提交后立即取消导致永久停在 CANCELLING”的竞态。

Window Chrome 的下载按钮现在提供：

- 活动任务数量角标。
- 新完成任务提示点。
- 任务下拉列表。
- 悬停任务行显示取消按钮。
- 点击任务行打开详情对话框。
- 任务阶段、进度、时间、当前文件和错误信息。
- 有活动任务时关闭应用会弹出确认对话框，确认后等待任务清理。

## 测试与验证

曾经执行并通过：

```text
:task:test :modpack:test :database:test :game:test :app:test
```

最后一次完整结果为 `BUILD SUCCESSFUL`。

之后又进行了以下未重新执行 Gradle 的 UI 小改动：

- 候选卡片改为 FlowRow。
- 卡片悬停 Tooltip 和整卡点击导入。
- 卡片左侧显示 Minecraft 版本图标。
- “可以导入之前装过的包”移动到 LazyColumn 内。

## 接手注意事项

- 仓库要求默认不执行 Git；只有用户明确授权时才执行 Gradle。
- 修改代码前先给出计划，并使用 `apply_patch`。
- 运行 Gradle 时应从 Windows 侧 `pwsh.exe` 执行，以复用 Windows Gradle 缓存。
- 修改 `TaskManager` 时要注意后台作用域的取消、任务完成回调和立即取消竞态。
- 修改 SQLDelight schema 后要同时检查 migration、query、Store 映射和测试数据库。
- 安装复制的核心一致性顺序是：复制临时目录 → 移动最终目录 → 保存数据库；失败时回滚目录。
