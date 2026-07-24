
• Native phrasing: Now that we have the firm section feature, I want all block changes within firm sections to be
recorded, including who performed each change, such as a player or entity. How should we implement this?

建议采用“提交捕获＋执行者上下文＋追加日志”3层设计。

1. 加深firm section查询接口

当前归属查询需要遍历玩家列表，不适合每次方块变化调用。为FirmSectionService增加：

fun ownerOf(level: ServerLevel, pos: BlockPos): UUID?

内部维护FirmSectionKey -> owner UUID反向索引，实现O(1)查询。现有结构见mc/21/src/main/kotlin/calebxzau/craftrdi/mc/
firmsection/FirmSectionState.kt:41。

2. 在真实提交点记录

Mixin注入Level.markAndNotifyBlock(...)，而不是仅监听NeoForge放置/破坏事件。

这个方法拥有：

- 方块坐标
- 修改前BlockState
- 修改后BlockState
- ServerLevel

NeoForge取消放置时不会走正式提交；确认放置后才调用这里，因此不会记录被取消又回滚的放置。mc/21/build/moddev/artifacts/
neoforge-21.1.233-sources/net/minecraft/world/level/Level.java:269、mc/21/build/moddev/artifacts/neoforge-21.1.233-
sources/net/neoforged/neoforge/common/CommonHooks.java:636

3. 使用执行者上下文

建立栈式MutationContext，在行为开始时压入执行者，结束时弹出：

sealed interface ChangePerformer {
data class Player(...)
data class Entity(...)
data class BlockEntity(...)
data class System(...)
}

上下文来源：

- 玩家破坏、使用物品、放置：ServerPlayerGameMode
- 玩家执行命令：Commands.performCommand
- 生物、掉落方块、投射物：实体tick
- 爆炸：Explosion的source entity
- 机器：BlockEntity ticker
- 流体、火焰、随机刻等：System

实体记录UUID、实体类型、名称，以及可确定时的owner player UUID，例如玩家射出的箭。

必须保留System/Unknown：并非所有变化都有玩家或实体，例如作物生长、流体扩散和随机刻。不能伪造执行者。

4. 日志数据

每条记录包含：

sequence
gameTime
realTime
dimension
firmSection
firmSectionOwner
blockPos
oldBlockState
newBlockState
performer
cause

只记录oldState != newState且坐标属于firm section的变化。

5. 使用追加日志存储

不要把高频日志塞进现有FirmSectionSavedData，它适合保存少量归属数据，不适合不断增长的历史。mc/21/src/main/kotlin/
calebxzau/craftrdi/mc/firmsection/FirmSectionSavedData.kt:27

建议保存到：

world/craftrdi/firm-section-changes/<section-key>/<segment>.bin

使用长度前缀NBT记录、单线程批量写入，在世界保存和服务器停止时flush。若永久保留全部变化，磁盘占用必然无限增长，需要后续
确定归档策略。

6. 兜底校验

模组如果直接修改LevelChunkSection，可能绕过正常Level接口。区块保存时可比较firm section快照Hash；发现日志状态不一致时写
入RECONCILE/UNKNOWN记录。但这种绕过无法可靠还原真实执行者和中间变化顺序。

实施顺序建议：

1. O(1)firm section归属查询。
2. ChangeRecord、ChangePerformer和MutationContext。
3. markAndNotifyBlock提交hook。
4. 玩家、实体、爆炸和系统上下文。
5. 追加日志与flush生命周期。
6. 取消放置、玩家破坏、TNT、苦力怕、活塞、流体和非firm section测试。

当前模组仍是client-only，因此以上首先只覆盖玩家托管的集成服务器；若要支持独立服务器，还需要把服务端代码和Mixin从
client-only声明中拆出来。mc/21/src/main/kotlin/calebxzau/craftrdi/mc/CraftRdiMod.kt:7