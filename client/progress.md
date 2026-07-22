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

2026-07-18

## Mod管理功能

- 首页整合包菜单新增独立“Mod管理”入口；Mod任务进行时普通启动、深度启动和删除入口禁用并显示任务进度。
- Mod管理页提供“管理/下载”两个Tab；管理页支持仅图标、列表、卡片网格3种布局并持久化布局选择。
- 本地扫描只读取整合包`mods`目录直接子级的`.jar`和`.jar.disabled`，支持Forge/NeoForge TOML及旧版`mcmod.info`。
- 支持按名称、文件名、slug、Mod ID搜索，按状态筛选和按名称、修改时间、大小、更新状态排序。
- 支持批量启用、停用、更新和永久删除；启用及在线安装前阻止重复Mod ID。
- 支持本地JAR选择和拖放导入；JAR元数据明确Loader或Minecraft版本不兼容时阻止，无法确认时要求风险确认。
- 下载页并行混合CurseForge和Modrinth结果；仅使用`mod_brief.db`精确映射去重，同一Mod优先Modrinth，不按名称猜测合并。
- 下载卡支持安装、重新启用、更新和选择降级；详情页支持稳定版、Beta、Alpha版本筛选和打开项目网页。
- 安装计划支持必需依赖、可选依赖、仅提示的工具依赖、冲突停用、已停用依赖重新启用和跨平台同Mod替换。
- 在线安装先下载到临时文件，完成哈希/ZIP/元数据/Mod ID校验后再替换目标文件。
- 批量更新和本地导入按文件继续执行，最终汇总部分成功与失败，不提供事务回滚。
- 新增Mod文件缓存和页面布局SQLDelight表及迁移；本地文件大小或修改时间变化时重新哈希和在线匹配。
- 整合包运行中只允许查看、搜索和刷新；同一整合包一次只允许一个Mod任务，Mod任务与整合包删除互斥。

## 本次验证

- 已完成源码级静态检查和两轮只读规格/规范复审。
- 用户授权后从Windows侧执行了本次新增的定向测试：`ModFileCacheStoreTest`、`UnifiedModCatalogTest`、`ModpackModFileServiceTest`、`ModpackModManagerTest`、`ModpackModStateTest`。
- 定向测试最终结果为`BUILD SUCCESSFUL`；同时完成`database`、`mod-catalog`、`modpack`和`app`相关源码及测试源码编译。
- 测试过程中修复了SQLDelight写入返回类型、导入计划多余花括号、Java Stream比较器调用和Compose `weight`错误显式导入。
- 未运行Git命令。

2026-07-19

## Mod在线刷新批量化

- `refreshOnline`不再逐Mod调用文件、项目和最新版本接口；现在集中收集引用后批量获取文件详情、项目详情和兼容更新。
- Modrinth通过`POST /version_files/update`按SHA-1批量查询当前Minecraft版本和Loader的更新。
- CurseForge通过`POST /mods`批量读取项目`latestFiles`；没有可用结果时才回退逐项目文件查询。
- 每个本地JAR会保留CurseForge和Modrinth候选，最终仍按Modrinth优先；首选平台失败或没有兼容稳定版时使用另一平台成功结果。
- 平台普通异常会转换为对应平台失败；取消异常继续传播；单个平台失败时保留另一平台结果并标记在线数据不完整。
- Mod缓存新增备用平台、项目和文件引用，并通过`6.sqm`迁移持久化，确保重新打开页面后仍能跨平台回退。
- 项目批量查询部分失败时保留缓存项目，避免Modrinth暂时失败导致项目链接切换到CurseForge。

## 本次验证

- 新增平台批量更新、普通异常部分成功、取消传播、缓存刷新批量调用、跨平台更新回退、缓存项目保留和旧缓存迁移测试。
- Windows侧执行`:database:test :mod-catalog:test :modpack:test`，结果为`BUILD SUCCESSFUL`。
- 完成规格与规范只读复审，未发现阻塞问题；未运行Git命令。

## 无传统Mod元数据JAR识别

- 本地JAR元数据新增Manifest `FMLModType`识别；`LIBRARY`、`GAMELIBRARY`、`LANGPROVIDER`等FML组件不再因缺少`mods.toml`或`mcmod.info`被判为无效。
- JAR可读性、本地元数据识别和在线精确匹配验证已拆分；可读但无本地元数据的JAR会参与CurseForge/Modrinth哈希匹配，匹配成功后可正常管理。
- 本地导入会接受FML组件，或接受目录精确匹配成功的无元数据JAR；无法本地识别且无法在线匹配的文件仍会拒绝。
- 在线目录下载的文件继续执行哈希和ZIP校验，不再额外要求必须声明Mod ID；存在声明Mod ID时仍执行冲突检查。
- Mod详情显示FML类型，列表状态区分库、游戏库、语言提供器和普通FML组件。

## 本次验证

- 新增Manifest-only FML库扫描、未知`FMLModType`拒绝、无元数据JAR在线刷新匹配、无元数据JAR目录匹配导入测试。
- Windows侧执行`:mod-catalog:test :modpack:test :app:test`，结果为`BUILD SUCCESSFUL`。
- 未运行Git命令。

## MC百科中文名称与简介

- 应用改为直接加载`mod-catalog`模块资源中的`mod_brief.db`，不再要求工作目录额外放置数据库。
- 内置SQLite资源会提取到进程临时文件并复用现有格式及完整性校验；Catalog关闭时同步删除临时文件。
- `UnifiedModCatalog`继续作为本地化缝：项目级`nameCnOverride`优先于通用`nameCn`，MC百科`intro`优先于平台简介，缺失字段回退Modrinth/CurseForge数据。
- 项目关联仍只使用CurseForge/Modrinth slug精确匹配，不按名称、文件名或Mod ID猜测。
- Mod管理3种布局和下载页通过现有统一项目模型自动显示中文名；详情页在中文名下保留平台英文原名。
- 管理页搜索同时匹配中文显示名、各平台英文名、各平台slug、文件名和声明Mod ID。
- Mod文件缓存通过`7.sqm`新增平台项目英文名，重启或在线刷新前仍保留中文显示名、英文搜索和详情副标题。
- 内置目录加载或运行期查询失败会写入日志并回退平台数据；关闭清理失败也不会中断应用退出。

## 本次验证

- 新增内置数据库资源打开和`kotlin-for-forge`查询、项目级中文名覆盖、通用中文名称/简介、本地目录运行期失败降级、中文显示后的英文名称搜索、缓存中英文名称重载和旧缓存迁移测试。
- Windows侧执行`:database:test :mod-catalog:test :modpack:test :app:test`，结果为`BUILD SUCCESSFUL`。
- 未运行Git命令。

## Mod简介优先于更新状态

- Mod管理首屏读取有效缓存后会立即通过本地`mod_brief.db`重新本地化项目，不等待在线文件或更新接口。
- 在线刷新改为`PROJECTS`和`UPDATES`两个阶段：文件匹配、项目信息和MC百科简介完成后先更新页面，再查询最新版本。
- 更新查询失败时保留已经显示的中文名和简介，只标记在线数据不完整。
- 卡片网格首行显示名称和状态，第二行显示最多2行简介，底部显示版本和文件大小；卡片中不再显示文件名。
- 简介区域固定为2行高度，空简介回退缓存或“暂无简介”，长版本文本会截断，避免网格卡片高度参差。
- 列表布局继续显示文件名，仅图标布局继续在Tooltip中提供文件名。
- 管理刷新和下载搜索分别维护在线数据不完整状态，顶部提示只反映当前Tab。

## 本次验证

- 新增缓存项目在首屏通过本地目录重新本地化、项目简介发射时尚未请求更新、当前Tab独立在线数据提示测试。
- Windows侧执行`:mod-catalog:test :modpack:test :app:test`，结果为`BUILD SUCCESSFUL`。
- 未运行Git命令。

2026-07-21

## CurseForge/Modrinth整合包文件导入

- “导入/安装整合包”页的安装包入口已接入单文件选择器，支持`.zip`和`.mrpack`，不支持拖放。
- 新增严格的根目录清单解析：CurseForge使用`manifest.json`，Modrinth使用`modrinth.index.json`；双清单、无清单、外层包装目录和自定义CurseForge覆盖目录会被拒绝。
- 解析后先显示确认框；名称和备注可编辑，MC版本与加载器只读，可选文件默认不选并支持全选/全不选。
- Modrinth按客户端环境跳过`unsupported`文件；安装顺序为清单下载文件、`overrides`、`client-overrides`，忽略`server-overrides`。
- 始终使用CraftRDI定义的加载器版本；不保存来源归档、平台项目或整合包版本。
- 本地文件按CraftRDI实例、已登记Minecraft实例、Downloads目录的顺序复用；Downloads最多扫描3层，每次安装只扫描一次。
- Modrinth校验大小和SHA-1；CurseForge优先SHA-1，缺失时使用大小和Murmur2。
- 下载最多8并发，任一已选文件失败会回滚整个`.installing`目录；覆盖完成后继续复用现有原子移动和数据库提交链。
- 新增归档解析与本地复用测试，覆盖Modrinth环境文件、CurseForge解析、根目录限制、无覆盖目录、下载主机白名单、大小写路径冲突和重命名Mod复用。
- 按仓库约束只完成源码级静态检查，未运行Gradle或Git命令。
