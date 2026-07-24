
read game source, i have an idea about minecraft network-efficient multiplaying:
1. player1 sets "firm sections" for a singleplayer world, then upload the firm sections to craftrdi server
2. afterwards, when player1 changes data of any part of firm section, the changed part will be updated on server
3. new player2 wanna join player1's world, he must have the same game registry with player1.(by hash checking instead
   of full compare)
   then he generate a new world with player1's settings, and download firmsections override corresponding parts of the
   new world
4. after firmsections are downloaded,player2 now opens his world and his integrated server(igs for abbr following)
   will be started
5. player2's igs's ticking should be paused, only processing terrain generating, no need process other game logic
   like block place/break, then we use proxy to connect player2 to player1's igs
   we use player1's igs logic to avoid tick conflict but no need transmit terrain from player1 to player2 for saving
   bandwidth, terrain will use player2's igs's
6. if player3,player4,player5 etc. joins, do the same method. every modify made by players in firm sections should be
   sent to craftrdi server
7. when player1(the world host) close his game or disconnect craftrdi,select a random player which may be player3
   connect to his world,his igs will immediately unpause and start ticking, proxy let other players connect to player3's
   igs
8. if player3 close or disconnect, do previous step again, choose new host , start his tick, and proxy connect his
   igs.
   do you have any advice, and tell me the cons and pros

结论：核心目标可行，但要把架构从“多个IGS同时参与同一世界”改成：

> 单一权威IGS负责游戏逻辑，其他玩家使用本地区块缓存提供地形数据；craftrdi负责内容存储、主机选举和迁移检查点。

决定性的Seam应放在“服务端发送区块—客户端装载区块”之间，而不是IGS生命周期之间。

## 对原方案的逐步判断

| 步骤 | 判断 | 建议 |
|---|---|---|
| 1 | 部分可行 | 当前firm section只保存所有权和坐标，不保存区块内容 |
| 2 | 可行 | 只允许当前权威主机上传，不能让所有玩家同时上传 |
| 3 | 方向正确 | registry hash不够，需要完整兼容性清单Hash |
| 4 | 不推荐 | player2无需真的打开本地世界或启动IGS |
| 5 | 按原描述不可行 | 应改成客户端从本地缓存装载地形 |
| 6 | 可行 | 所有修改由权威主机形成版本化快照 |
| 7 | 可行但不能“立即” | 需要检查点、租约、epoch和重新连接 |
| 8 | 同上 | 不能随机选择，必须选择拥有最新完整状态的节点 |

## 第5步为什么不能直接工作

原版服务端在[PlayerChunkSender.java](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/server/network/PlayerChunkSender.java:50>)中发送`ClientboundLevelChunkWithLightPacket`，客户端在[ClientPacketListener.java](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/client/multiplayer/ClientPacketListener.java:747>)中把这个区块直接写入当前`ClientLevel`。

玩家从单人世界连接代理时，[ConnectScreen.startConnecting](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/client/gui/screens/ConnectScreen.java:58>)首先调用`minecraft.disconnect()`，而该流程会清空并等待本地IGS关闭：[Minecraft.java](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/client/Minecraft.java:2146>)。

因此普通Minecraft客户端不能：

```text
游戏逻辑来自player1的IGS
+
地形来自player2的IGS
```

一个普通TCP代理也不能改变这一点，因为它只转发数据包，不会组合两个世界。

## 推荐架构

```text
                         ┌─ firm-section对象存储
player1权威IGS ──────────┼─ 世界检查点和版本清单
       │                 └─ 主机租约与epoch
       │
       └── 区块Hash/实时游戏数据
                    │
                 公网代理
                    │
       ┌────────────┼────────────┐
       │            │            │
    player2       player3       player4
 本地区块缓存    本地区块缓存    本地区块缓存
 无运行中IGS     无运行中IGS     无运行中IGS
```

正常游戏期间只有player1的IGS运行并处理游戏逻辑。player2本地保存的是可以注入`ClientLevel`的区块缓存，不是另一个正在运行的世界。

你在`rdi5`已经有接近这个方向的实现：

- 服务端发现客户端具有相同Hash时，只发送区块引用，否则允许请求完整区块：[RdiChunkCacheServer.java](</mnt/c/Users/calebxzhou/Documents/coding/rdi5/server/mc/1.20.1-forge/src/main/java/calebxzhou/rdi/mc/server/chunkcache/RdiChunkCacheServer.java:123>)
- 客户端异步读取缓存，然后在客户端线程应用；缓存不存在或损坏时请求完整区块：[RdiChunkCacheClientHandler.java](</mnt/c/Users/calebxzhou/Documents/coding/rdi5/client/mc/1.20.1-forge/src/main/java/calebxzhou/rdi/mc/client/chunkcache/RdiChunkCacheClientHandler.java:154>)

这条路线比运行备用IGS浅得多，也更符合Minecraft原有协议。

## 自定义协议建议

最小协议可以包含：

- `ClientHello`
    - 协议版本
    - `worldId`
    - `compatibilityRoot`
    - 客户端缓存能力

- `WorldManifest`
    - 当前`epoch`
    - 权威主机ID
    - firm-section清单Hash
    - 最新检查点版本

- `ChunkReference`
    - 维度
    - 区块坐标
    - revision
    - 内容Hash
    - requestId

- `ChunkMiss`
    - 客户端找不到或校验失败时请求完整区块

- `ChunkFallback`
    - 权威主机返回原版完整区块内容

客户端必须先装载基础区块，再处理对应的方块更新、方块实体、光照和卸载包。否则会出现“增量先到、基础区块后到”的状态覆盖问题。

内容Hash建议使用SHA-256或BLAKE3。短`long`Hash可用于本地快速索引，但不能作为云端内容真实性和防篡改依据。

## 不要只检查registry hash

NeoForge确实能够生成和同步Registry Snapshot：[RegistryManager.java](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/neoforged/neoforge/registries/RegistryManager.java:211>)。但Registry相同不代表世界生成结果一定相同。

`compatibilityRoot`至少应覆盖：

- Minecraft版本
- NeoForge版本
- 模组文件Hash
- 数据包Hash
- 世界生成Registry
- 服务端和世界生成相关配置
- 世界种子和生成器设置
- craftrdi协议版本

客户端可以尝试本地生成，但生成后必须计算内容Hash。与权威Hash不一致时必须回退下载，不能相信“理论上应该一致”。

## firm section目前不包含实际世界数据

现在的[FirmSectionService.kt](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/src/main/kotlin/calebxzau/craftrdi/mc/firmsection/FirmSectionService.kt:7>)和[FirmSectionSavedData.kt](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/src/main/kotlin/calebxzau/craftrdi/mc/firmsection/FirmSectionSavedData.kt:27>)只保存：

- 玩家UUID
- 维度
- chunkX
- sectionY
- chunkZ

真正的区块持久化内容远不止方块。`ChunkSerializer.write`还会保存：

- block states和biomes
- 光照
- block entities
- block/fluid scheduled ticks
- heightmaps
- structures
- NeoForge attachments

具体可见[ChunkSerializer.java](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/world/level/chunk/storage/ChunkSerializer.java:287>)。

因此建议分成两种存储格式：

- `ClientChunkBlob`：给客户端渲染和缓存，格式接近`ClientboundLevelChunkWithLightPacket`。
- `MigrationCheckpoint`：给新主机恢复IGS，保存完整磁盘NBT、实体、玩家数据和全局SavedData。

这两个模块不能混为一个。

## 修改上传策略

不要尝试监听每一种方块和模组数据修改。`setBlockState`无法覆盖：

- 方块实体内部NBT变化
- 实体变化
- scheduled ticks
- POI
- 模组attachments
- 全局SavedData

更可靠的Seam是区块序列化或保存完成时：

1. firm chunk变脏。
2. 延迟合并多次修改。
3. 生成规范化快照。
4. 计算Hash。
5. 后台上传不可变Blob。
6. 用CAS更新该section/chunk的revision清单。

只有当前租约持有者可以提交新revision。其他玩家直接上传世界修改会造成冲突，也会允许恶意客户端伪造方块和物品。

## 主机迁移必须增加的机制

不能简单“随机选player3并解除暂停”，需要中央协调：

1. craftrdi为世界维护单调递增的`epoch`。
2. 当前主机持有短期租约并持续heartbeat。
3. 只有租约持有者能上传权威状态。
4. 正常迁移时，旧主机暂停tick并调用完整保存。
5. 上传最终检查点和提交序号。
6. 新主机确认拥有全部Blob后取得`epoch+1`租约。
7. 新主机启动IGS并开放端口。
8. 代理切换路由，客户端重新登录。

Minecraft已有`ClientboundTransferPacket`支持连接迁移，但它本质上仍会断开并重新登录：[ClientCommonPacketListenerImpl.java](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl.java:280>)。无法安全地把现有加密TCP会话直接切到另一个IGS。

新主机选择条件应包括：

- 拥有最新完整检查点
- 兼容性Hash一致
- 有足够内存和CPU
- 反向隧道可用
- 网络质量较好
- 最近heartbeat稳定

必须使用epoch fencing阻止旧主机恢复网络后继续提交数据，否则会发生split-brain。

## 暂停IGS的价值

原版冻结tick时，时间、scheduled ticks、raid等主要逻辑会停止，但区块任务仍有机会继续处理：[ServerLevel.java](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/server/level/ServerLevel.java:336>)、[ServerChunkCache.java](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/server/level/ServerChunkCache.java:315>)。

不过，同一Minecraft客户端连接远程主机时无法正常保留自己的IGS。如果确实需要热备，应运行独立的headless JVM，而不是玩家客户端里的IGS。这会显著增加内存和CPU占用。

我建议第一版采用冷备：本地保持最新检查点文件，主机失效后再启动IGS。迁移会慢几秒到几十秒，但实现难度小很多。

## 优点

- 已缓存或可本地生成的区块几乎不消耗主机上行带宽。
- craftrdi可以按内容Hash跨玩家去重。
- 主机仍是唯一权威来源，不会发生正常游戏tick冲突。
- 玩家本地已有检查点，可支持主机迁移和灾难恢复。
- 代理提供稳定公网地址，玩家不需要处理NAT和动态端口。
- 缓存失败时能回退原版完整区块，系统可以渐进部署。

## 缺点

- 实现复杂度很高，尤其是数据包顺序、维度切换和断线恢复。
- 本地生成并不保证确定性，必须始终保留完整区块回退路径。
- firm section不足以恢复完整服务器状态。
- 实体、玩家、SavedData和模组attachments需要独立同步。
- 异步上传意味着主机突然崩溃时可能丢失最后几秒修改。
- 主机迁移不可能完全无感，至少需要一次重新登录。
- Hash、压缩和本地生成会增加CPU、磁盘和启动时间。
- craftrdi会存储用户世界内容，需要配额、认证、加密和删除机制。
- 自定义协议必须严格验证长度、维度、revision和Hash，避免恶意NBT或内存攻击。

最值得先做的不是多IGS，而是一个垂直切片：

> player1正常托管世界→player2正常连接→权威主机发送区块Hash→player2从本地缓存装载→缓存失败请求原版完整区块。

这个切片跑通后，再加入firm-section云端Blob，最后才做主机迁移。

第一步应实现`Chunk Reference v1`：只解决“客户端已有区块时，主机不再发送完整区块”。

暂时不要做firm-section云同步、代理、主机迁移或备用IGS。

## 第1个垂直切片

目标流程：

```text
player1的IGS准备发送完整区块
        ↓
计算区块内容Hash
        ↓
发送ChunkReference
        ↓
player2查询本地缓存
   ├─ 命中：本地装载
   └─ 未命中：发送ChunkMiss
                    ↓
             player1发送原版完整区块
                    ↓
             player2保存到本地缓存
```

第一次进入世界基本都会回退下载；第二次进入相同区域才体现带宽节省。

## v1协议

只定义2个自定义Payload：

```text
S2C ChunkReference
- dimensionId
- chunkX
- chunkZ
- contentHash
- requestId

C2S ChunkMiss
- dimensionId
- chunkX
- chunkZ
- contentHash
- requestId
```

服务端保存短期pending request，`ChunkMiss`必须完全匹配：

- 当前连接
- dimension
- chunkX/Z
- contentHash
- requestId
- TTL

这样客户端不能利用协议请求任意未加载区块。

v1不发送缓存manifest。服务端始终先发引用，缓存未命中会多1次往返；等正确性验证完成，再增加manifest优化冷缓存延迟。

## 实施顺序

### 1.建立区块Blob模块

定义很小的Interface：

```text
put(blob) -> contentHash
get(contentHash) -> blob?
```

准备2个Adapter：

- 本地文件Adapter：正式使用。
- 内存Adapter：测试使用。

Blob直接保存`ClientboundLevelChunkWithLightPacket`里的chunk data和light data编码结果，不自行设计方块格式。这样客户端可以复用原版[ClientPacketListener.java](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/client/multiplayer/ClientPacketListener.java:747>)的装载路径。

内容Hash使用SHA-256。缓存目录建议：

```text
<gameDirectory>/craftrdi/chunk-cache/blobs/<sha256>
```

### 2.先被动保存完整区块

在客户端收到原版`ClientboundLevelChunkWithLightPacket`后：

1. 编码chunk data和light data。
2. 后台计算Hash。
3. 写入本地Blob Adapter。

这一阶段不节省带宽，但先验证Blob能够完整编码、读取和解码。

### 3.注册自定义Payload

使用NeoForge21.1.233的`RegisterPayloadHandlersEvent`：

- `ChunkReference`注册为`playToClient`。
- `ChunkMiss`注册为`playToServer`。
- 协议版本从`"1"`开始。
- 暂时设为必需协议，因为没有该协议的客户端不能正确接收被替换的区块包。

网络注册和Payload放在独立`chunkcache`包，不塞进`CraftRdiMod`。

### 4.替换服务端完整区块发送

Seam放在[PlayerChunkSender.sendChunk](</mnt/c/Users/calebxzhou/Documents/coding/craftrdi/mc/21/build/moddev/artifacts/neoforge-21.1.233-sources/net/minecraft/server/network/PlayerChunkSender.java:76>)附近：

1. 先构造原版完整区块包。
2. 对它的chunk data和light data计算Hash。
3. 注册pending request。
4. 发送`ChunkReference`。
5. 暂停发送原版完整区块。

客户端发回合法`ChunkMiss`后，再从当前`ServerLevel`构造最新原版区块包发送。若区块在等待期间已经变化，应发送最新完整内容，而不是旧Blob。

### 5.客户端处理命中和未命中

收到`ChunkReference`后：

- 工作线程读取和解码Blob。
- 客户端线程调用原版区块应用逻辑。
- 缓存不存在、Hash错误或解码失败时发送`ChunkMiss`。
- 收到回退完整包后走原版处理，并重新缓存。

必须保留线程分工：

```text
工作线程：读文件、校验Hash、解码
客户端线程：updateLevelChunk、应用光照、触发区块加载
```

### 6.解决数据包顺序

这是v1最重要的正确性要求。

在基础区块尚未从缓存装载完成时，暂存同区块的：

- 单方块更新
- section批量方块更新
- 方块实体更新
- biome和light更新
- forget chunk

基础区块完成后按原顺序回放。切换维度或断开连接时丢弃旧队列，并使用connection generation防止旧工作线程结果写进新世界。

相邻`rdi5`实现已经有可复用的处理模型：[RdiChunkCacheClientHandler.java](</mnt/c/Users/calebxzhou/Documents/coding/rdi5/client/mc/1.20.1-forge/src/main/java/calebxzhou/rdi/mc/client/chunkcache/RdiChunkCacheClientHandler.java:154>)。

## v1明确不包含

- 本地地形生成
- firm-section上传
- craftrdi后端
- 缓存manifest
- 压缩算法优化
- LAN代理
- 主机选举和迁移
- 备用IGS
- 实体缓存

实时实体、玩家和方块修改包仍全部由权威IGS正常发送。v1只替换初始完整区块包。

## 完成标准

使用player1托管同一个单人世界，player2测试2次：

1. 第1次进入：
  - 大多数区块cache miss。
  - 自动回退到原版完整区块。
  - 地形、光照和方块实体正常。
2. 退出并重新进入：
  - 相同区块cache hit。
  - 不再接收对应完整区块包。
  - 后续放置、破坏方块仍正常同步。
3. 删除1个Blob后再次进入：
  - 只有该区块回退下载。
4. 切换维度：
  - 不出现旧维度区块或延迟更新污染。
5. 增加简单统计：
  - cache hit数量
  - cache miss数量
  - 避免发送的完整区块字节数
  - 回退发送字节数

这个切片稳定后，第2步才是把Blob上传到craftrdi，让新玩家不必先从player1下载一次。

