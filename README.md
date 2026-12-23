# ZoneJS

Minecraft 26.1.2 · NeoForge 26.1.2.116 · KubeJS 26.1.2-8.0.8 · Java 25

## 0.1.0 区域核心

安装 KubeJS、Rhino 及其前置。全局对象 `Zones` 仅在 `kubejs/server_scripts` 中注册。区域存入对应维度的 `data/zonejs/zones.dat`，无须加载覆盖范围内的区块。手动区域使用长方体。自动建区见 0.2.0，进出事件见 0.3.0，保护规则和可取消的玩家事件见 0.4.0，父子关系、实体跟随、临时区域和定时器见 0.5.0，管理指令和边界预览见 0.6.0，组合形状和安全落点见 0.7.0，随结构保存区域见 0.8.0，按结构 NBT 文件附加区域见 0.9.0，区域复制、碰撞和交互事件见 0.10.0。

升级旧世界前请备份。26.1.2 版主世界区域文件位于 `dimensions/minecraft/overworld/data/zonejs/zones.dat`，ZoneJS 不会自动导入旧版的 `data/zonejs_zones.dat`。

### 第一块区域

将以下内容保存为 `kubejs/server_scripts/zones.js` 后重启服务器。示例在主世界创建一个大厅和一个高优先级子范围，二者各自独立。删除脚本不会删除存档中的区域。

```js
ServerEvents.loaded(event => {
    const level = event.server.overworld()
    const hall = Zones.getOrCreate(level, 'castle', -32, 50, -32, 31, 90, 31)
    hall.setName('城堡大厅').addTag('dungeon').setPriority(10)
    const gate = Zones.getOrCreate(level, 'gate', -2, 64, -32, 2, 70, -28)
    gate.setName('北门').addTag('entrance').setPriority(20)

    const nbt = hall.getPersistentData()
    if (!nbt.contains('stage')) nbt.putInt('stage', 1)
    const starts = hall.increment('server_starts', 1)
    const hits = Zones.at(level, 0, 65, -30)
    console.info('ZoneJS starts=' + starts + ' first=' + hits.get(0).getName())
})
```

重新启动后，示例应仍只有一座相同范围的大厅和一扇北门，北门排在前面，启动计数继续增长。这里使用的是服务器加载事件，单独重载脚本不会再次执行这段初始化。

### 查询与创建

坐标均为整数方块坐标，两个角点可颠倒，最小和最大坐标都包含在内。传入实体时按脚下所在方块判断。以下 `level` 指服务端维度对象，`entity` 包含玩家。

| 调用 | 返回结果 |
| --- | --- |
| `Zones.create(level, id, x, y, z, x2, y2, z2)` | 新实例，每次分配新 UUID |
| `Zones.getOrCreate(level, id, x, y, z, x2, y2, z2)` | 按维度、定义 ID 和完整范围匹配手动区域，未找到时创建 |
| `Zones.getByUUID(level, uuid)` | 唯一实例，未找到返回 null |
| `Zones.byId(level, id)`、`Zones.byName(level, name)`、`Zones.byTag(level, tag)` | 所有精确匹配的区域，标签不带井号 |
| `Zones.count(level)`、`Zones.all(level)` | 当前维度总数或实例列表 |
| `Zones.at(entity)`、`Zones.at(level, x, y, z)` | 覆盖该位置的所有区域 |
| `Zones.primary(entity)` | 排在首位的启用区域，没有则返回 null |
| `Zones.intersecting(level, x, y, z, x2, y2, z2)` | 与指定长方体至少共用一个方块的区域 |
| `Zones.within(entity, radius)`、`Zones.within(level, x, y, z, radius)` | 到范围最近方块的三维直线距离不超过半径的区域 |
| `Zones.nearest(entity)`、`Zones.nearest(entity, selector)`、`Zones.nearest(level, x, y, z, selector)` | 最近区域或 null，可传定义 ID、`#dungeon` 或空字符串 |

列表按优先级从高到低、创建游戏刻从早到晚、UUID 字典序排序。最近区域首先比较距离，平局时沿用上述顺序。点查询与范围查询使用分层空间索引。`nearest` 和按名称、标签、定义筛选会遍历该维度实例，不建议在每个实体的每刻回调中调用。

### 区域实例

- `getId()` 可重复，用来表达一类区域。`getUuid()` 标识唯一实例。`getDimension()`、`getCreatedTime()` 返回维度编号和创建游戏刻。
- `getName()`、`setName(name)`、`getPriority()`、`setPriority(value)` 管理显示名称与优先级。
- `getTags()`、`addTag(tag)`、`removeTag(tag)`、`hasTag(tag)` 管理多个区分大小写的标签。
- `getMin()`、`getMax()`、`getCenter()` 返回方块坐标。`getBounds()` 返回不可变边界。`setBounds(x, y, z, x2, y2, z2)` 更新索引并保留 UUID 和数据。之后用旧坐标调用 `getOrCreate` 会创建另一个区域。
- `contains(entity)`、`contains(x, y, z)`、`intersects(otherZone)`、`distanceTo(x, y, z)` 提供空间判定。区域内部的距离为零。
- `getPersistentData()` 返回当前实例的可写 NBT。`getPlayerData(player)` 或 `playerData(uuid字符串)` 访问该区域中指定玩家的独立 NBT。`getInt(key)` 和 `increment(key, delta)` 操作区域 NBT 内的整数。
- `remove()` 永久删除区域及其数据，首次成功返回 true。`isRemoved()` 可检查引用是否失效。

区域及其 NBT 只应在服务端主线程操作。跨重启请保存维度和 UUID 后重新查询。修改属性、边界、标签及 NBT 均随世界保存。

## 0.2.0 结构自动建区

把定义放进 `kubejs/startup_scripts/zone_structures.js`，修改后完整重启。无定义时仍可恢复 0.8 的内嵌区域。示例中的绑定可以独立选用。

```js
ZoneEvents.definitions(event => {
    event.create('ancient_city')
        .structure('minecraft:ancient_city')
        .dimension('minecraft:overworld')
        .bounds('structure')
        .expand(10, 5, 10)
        .name('深暗古城')
        .tag('dungeon')
        .tag('dangerous')
        .priority(100)
        .persistent(true)

    event.create('village_rooms')
        .structure('minecraft:village_plains')
        .bounds('pieces')
        .piece('minecraft:jigsaw')
        .name('平原村庄部件')

    event.create('small_house')
        .template('minecraft:village/plains/houses/plains_small_house_1')
        .name('村庄小屋')
        .priority(120)

    event.create('town_center')
        .jigsaw('minecraft:village/plains/town_centers')
        .bounds('pieces')
        .name('拼图中心')

    event.create('oak_site')
        .feature('minecraft:oak')
        .expand(3, 6, 3)
        .name('橡树周边')
})
```

### 来源与边界

| 方法 | 覆盖范围 | 同一维度、定义 ID、来源类型和来源 ID 下的去重依据 |
| --- | --- | --- |
| `structure(id)` | 自然生成、`/place structure` 和调用原版结构分区块放置流程的模组 | 结构起始区块 X、Z |
| `template(id)` | `/place template`、结构方块、生成过程中的具名模板 | 旋转及镜像后的完整包围盒 |
| `jigsaw(poolId)` | `/place jigsaw` 和拼图方块调用的原版拼图生成流程 | 起始方块 X、Y、Z |
| `feature(id)` | 成功执行的 `/place feature` | 指令目标方块 X、Y、Z |

- `bounds('structure')` 默认取整体包围盒。`bounds('pieces')` 用多个部件包围盒的并集表示一个区域，空隙不算区域。坐标查询、相交判定和最近距离都会考虑空隙。`getMin()`、`getMax()` 和 `getCenter()` 仍基于外接长方体。
- `piece(id)` 自动启用部件模式。多次调用表示匹配任一部件类型。没有符合条件的部件时跳过。部件类型指结构部件注册表里的类型，例如 `minecraft:jigsaw` 也可能包含道路。要指定某栋房屋，请直接绑定它的模板编号。
- 部件模式只用于结构与拼图。模板默认使用完整模板范围，包含空气和未实际变更的方块，可用 0.9 的 `localBox` 指定局部范围。地物没有统一的成品包围盒，默认只覆盖目标方块。`expand(x, y, z)` 在各轴两侧分别扩展非负格数，部件模式下对每个部件分别扩展。
- 一个定义可多次调用来源方法绑定多个编号。定义 ID 在启动脚本内唯一，不同定义可以覆盖同一地点。结构与其内部模板若分别绑定会各有独立实例。
- `dimension(id)` 限制生效维度，默认允许所有维度。`persistent(false)` 的实例只保留在当前运行期间，重启不会自动重建它。默认持久化。
- 仅处理安装后经过对应放置流程的生成操作。已生成的区块不会在加载时自动补录。`/fill`、`/clone`、WorldEdit 直接写方块、匿名模板以及绕开原版入口的模组没有可供匹配的结构编号。

### 生成事件与查询

把下例放进 `kubejs/server_scripts/zone_generated.js`。这个事件只在创建新的自动区域时触发。生成线程只提交边界快照，服务端主线程稍后处理，因此同一条命令链中立即查询可能还没有结果。自然结构首次分区块放置后即可建区，事件不保证整座结构的区块都已生成或加载。

```js
ZoneEvents.structureGenerated(event => {
    const zone = event.zone
    if (zone.hasTag('dungeon')) {
        zone.getPersistentData().putInt('stage', 1)
    }
    console.info('Zone created ' + zone.getUuid() + ' from ' + zone.getSourceId())
})
```

- `event.level` 是服务端维度。`Zones.byStructure(level, 'minecraft:ancient_city')` 查询由该结构编号生成的所有区域。按模板、地物或拼图定义查询可用 `Zones.byId(level, 'small_house')`。
- `zone.getSourceType()` 返回 `manual`、`structure`、`template`、`jigsaw`、`feature` 或 `embedded`。`getSourceId()` 和 `getSourceAnchor()` 分别返回来源编号和去重坐标字符串，手动区域返回空字符串。`getPieces()` 返回部件边界列表，整体模式为空。`isPersistent()` 表示是否写入存档。
- 跨区块、重启后原地重复放置均保留同一实例及其 NBT。修改定义不会覆盖已存在的实例。手动 `setBounds` 会用一个长方体替换原部件并集，保留来源标识和 UUID。`remove()` 后再次放置可生成新实例。手动 `getOrCreate` 只复用手动区域。

### 验收建议

在测试存档空旷处运行 `/place template minecraft:village/plains/houses/plains_small_house_1 ~ ~ ~`。相同位置和朝向重复放置两次，应只出现一次小屋建区记录。重启后原地再放应保留原 UUID。平原村庄同时匹配村庄和小屋时，进入小屋的点查询应将优先级较高的小屋列在前面。

## 0.3.0 进出、探索和生命周期事件

将下面的示例放入 `kubejs/server_scripts/zone_events.js`，可用 `/reload` 重载。沿用前面的城堡大厅和北门。示例为首次进入城堡的每名玩家发放一颗钻石。

```js
ZoneEvents.playerEnter('castle', event => {
    event.player.tell('进入' + event.zone.getName() + '，当前人数 ' + event.playerCount)
})

ZoneEvents.playerFirstEnter('castle', event => {
    event.player.give('minecraft:diamond')
})

ZoneEvents.firstDiscovered('castle', event => {
    event.zone.getPersistentData().putString('discoverer', event.player.getStringUUID())
})

ZoneEvents.playerStay('#dungeon', event => {
    if (event.stayTicks == 200) event.player.tell('你已在这里连续停留 10 秒')
})

ZoneEvents.playerLeave('castle', event => {
    console.info('Castle leave: ' + event.reason + ', ticks=' + event.stayTicks)
})

ZoneEvents.occupied('gate', event => {
    console.info('Gate occupied')
})

ZoneEvents.empty('gate', event => {
    console.info('Gate empty')
})

ZoneEvents.entityEnter('#dungeon', event => {
    if (event.entity.type == 'minecraft:zombie') event.zone.increment('zombie_entries', 1)
})

ZoneEvents.entityLeave('castle', event => {
    if (event.entity.type == 'minecraft:zombie') console.info('Zombie left: ' + event.reason)
})
```

所有本节事件都支持省略筛选条件、传入定义 ID 或传入 `#标签`。例如 `ZoneEvents.playerEnter(event => { ... })` 观察所有区域。每个匹配的监听器各执行一次。重叠区域各自判定，优先级只决定同次进入的先后顺序。0.2 的 `structureGenerated` 仍使用无筛选参数的写法。

### 事件清单

| 事件 | 触发时机 |
| --- | --- |
| `playerEnter`、`playerLeave` | 玩家进入、离开当前区域实例 |
| `entityEnter`、`entityLeave` | 非玩家实体进入、离开，包含生物、掉落物和投射物 |
| `playerStay`、`entityStay` | 连续停留每满 20 游戏刻触发，离开重进重新计时 |
| `playerFirstEnter` | 当前玩家首次进入此区域实例 |
| `firstDiscovered` | 此区域首次有玩家进入 |
| `occupied`、`empty` | 玩家数从零变为一或从一变为零，其他实体不计入 |
| `playerLogin`、`playerLogout`、`playerRespawn` | 玩家在该区域内登录、退出、重生 |
| `playerDeath`、`entityDeath` | 玩家或其他生物的死亡事件到达服务端最低优先级时，按死亡位置判断 |
| `created`、`removed` | 创建新实例、永久删除实例。复用已有实例不触发创建 |
| `loaded`、`unloaded` | 维度内存档实例恢复追踪、维度卸载。普通区块加载和卸载不触发 |
| `activated`、`deactivated` | `setActive(true)`、`setActive(false)` 实际改变状态时 |
| `changed` | 修改名称、优先级、标签、边界、规则、父级、跟随绑定或模板导出开关。直接写 NBT 不触发 |

### 事件字段与区域 API

- `event.level` 和 `event.zone` 表示事件所在维度和区域。`event.entity` 为当事实体，玩家事件还提供 `event.player`。生命周期事件没有当事实体。`occupied` 和 `empty` 提供触发人数变化的玩家。
- `event.playerCount` 为当前追踪的玩家数量。`event.stayTicks` 在停留和离开时为连续游戏刻数，其他事件为零。20 刻在正常刻速下约为一秒。
- `event.reason` 标识原因。正常位置采样为 `position`，离开还可能是 `logout`、`death`、`dimension`、`unload`、`discard`、`untracked`、`removed`、`deactivated`。`changed` 的原因是 `name`、`priority`、`tags`、`bounds`、`rules`、`parent`、`follow` 或 `templateExport`。
- `zone.getPlayers()` 返回玩家列表快照，`getPlayerCount()` 返回人数。`isDiscovered()`、`hasVisited(player)`、`hasVisited(uuid字符串)`、`getVisitorCount()` 用于查询历史探索情况。历史按区域实例和玩家 UUID 保存，独立于自定义 NBT。没有监听首次探索事件时也会记录。临时区域随重启清空。
- `zone.setActive(false)` 让当前成员离开并暂停新进出检测，状态随持久化区域保存。`zone.setActive(true)` 后在下次采样重新判定。停用区域仍可通过空间查询和 UUID 找到，`Zones.primary(entity)` 只返回启用的区域。
- `created` 在手动创建方法返回之前触发，后续链式设置会触发 `changed`。自动生成的区域在套用定义后触发 `created`，随后触发 `structureGenerated`。删除区域会结束追踪，已删除实例仅供读取元信息。维度卸载会清空追踪记录，不会为全部实体补发离开事件，卸载回调不适合写入存档。

### 采样与测试

服务端按实体所在方块判定。玩家在维度刻末采样，非玩家实体仅在注册进出或停留监听后追踪。跨维度、死亡、退出和卸载会清理对应记录。位置或区域索引没有变化时复用上一次空间判断。高速度移动或传送只比较采样到的位置，一刻内穿过区域且两端都在外面时不会触发。本节事件为事后通知。移动拦截见 0.4.0。

1. 两名玩家依次进入大厅。每人只领一次首次奖励，发现者只记录第一名。重进、重登和重启后不会重复发放。
2. 从大厅走进北门，第一人进入触发一次 `occupied`，最后一人离开触发一次 `empty`。离开北门但仍在大厅时，大厅停留计时应继续。
3. 在大厅内停留 200 刻，检查提示。再测试死亡、跨维度和退出，检查一次离开只产生一条日志。
4. 让僵尸经过大厅边界，检查 `zombie_entries`。修改区域边界或停用后重新启用，静止玩家也应在下一次采样时更新状态。

## 0.4.0 区域保护与进出限制

规则可配置在结构定义或区域实例上。默认全部未设置，启用某条规则只需指定布尔值。持久化区域会保存规则、单项物品设置和豁免。旧存档可直接读取。

### 随结构生成保护区

放在 `kubejs/startup_scripts/zone_protection.js`。自然生成或用 `/place structure minecraft:village_plains` 放置平原村庄时，新区域自动套用下列规则。改定义不会改写已生成的区域。

```js
ZoneEvents.definitions(event => {
    event.create('protected_village')
        .structure('minecraft:village_plains')
        .bounds('structure')
        .name('受保护的村庄')
        .tag('safe')
        .priority(10)
        .allowPVP(false)
        .allowBlockBreak(false)
        .allowBlockPlace(false)
        .allowExplosion(false)
        .bypassTag('builder')
})
```

### 修改已有区域与设置例外

放在 `kubejs/server_scripts/zone_protection.js`。沿用 0.1 的城堡坐标。大厅禁用物品但允许面包，北门只放开物品使用，仍然沿用大厅的禁止破坏规则。

```js
ServerEvents.loaded(event => {
    const level = event.server.overworld()
    const hall = Zones.getOrCreate(level, 'castle', -32, 50, -32, 31, 90, 31)
    hall.setPriority(10).allowBlockBreak(false).allowItemUse(false)
        .itemRule('minecraft:bread', true).bypassTag('builder')
    const gate = Zones.getOrCreate(level, 'gate', -2, 64, -32, 2, 70, -28)
    gate.setPriority(20).allowItemUse(true)
    console.info('Gate blockBreak=' + Zones.allows(level, 0, 65, -30, 'blockBreak'))
})
```

- `zone.rule('blockBreak', false)` 等价于 `zone.allowBlockBreak(false)`。`getRule(key)` 读取本区域的设置，未设置返回 null。`clearRule(key)` 恢复未设置。修改实例规则触发 `changed`，原因为 `rules`。
- 重叠时每条规则单独判定。跳过停用、豁免和未设置该规则的区域，在余下区域中按优先级、创建时间、UUID 选第一条。显式 true 可以覆盖低优先级区域的 false，原版和其他模组仍可拒绝操作。
- `itemRule(id, allow)` 按物品注册 ID 覆盖本区域的 `itemUse`，用 `clearItemRule(id)` 移除。不同区域仍先比区域优先级。物品例外不覆盖方块或实体交互限制。
- `Zones.allows(level, x, y, z, key)` 查询指定位置，`Zones.allows(player, key)` 查询玩家脚下并考虑其豁免。两者仅查询单点通用规则，不检查具体物品、另一端的位置或脚本取消结果。

| 规则键 | 快捷方法 | 传入 false 时的效果 |
| --- | --- | --- |
| `pvp` | `allowPVP` | 攻击者或受害者当前位置禁止 PVP 即阻止玩家互伤，包括能追溯到玩家的间接伤害 |
| `damage` | `allowDamage` | 按受伤者位置取消生物和玩家的伤害事件，包括环境伤害 |
| `blockBreak` | `allowBlockBreak` | 禁止玩家破坏目标方块 |
| `blockPlace` | `allowBlockPlace` | 禁止放置方块。多方块放置只要一个位置受限就取消整次放置 |
| `blockInteract` | `allowBlockInteract` | 禁止右键目标方块，连同当次手持物品操作一起取消 |
| `entityInteract` | `allowEntityInteract` | 按目标实体位置禁止右键交互 |
| `explosion` | `allowExplosion` | 从爆炸影响列表中逐一排除区内方块和实体，区外仍会受影响 |
| `mobSpawn` | `allowMobSpawn` | 拒绝服务端主线程的生物生成位置检查，包含友善生物。世界生成、刷怪蛋、`/summon` 等可能绕开检查 |
| `itemUse` | `allowItemUse` | 按玩家位置禁止右键使用手持物品及开始持续使用，不中断已开始的使用 |
| `itemPickup` | `allowItemPickup` | 禁止区内玩家拾取掉落物，物品留在地上 |
| `enter` | `allowEnter` | 阻止玩家从区域外进入 |
| `exit` | `allowExit` | 阻止玩家从区域内离开 |
| `teleport` | `allowTeleport` | 起点或终点禁传即拒绝，包含同一区域内跨方块传送 |

### 可取消的玩家事件

下例放入服务端脚本。给玩家加 `castle_pass` 原版实体标签后即可进入城堡。第二个示例按区域标签禁止传送离开，仍允许步行离开。

```js
ZoneEvents.beforePlayerEnter('castle', event => {
    if (!event.player.entityTags().contains('castle_pass')) event.cancel()
})

ZoneEvents.beforePlayerLeave('#safe', event => {
    if (event.reason == 'teleport') event.cancel()
})
```

- 两个事件都支持全局、定义 ID 和 `#标签`。先检查静态规则，再依次检查离开、进入，任一回调取消即拒绝本次移动。只对实际跨越的区域边界派发。不要在这里发奖励，成功进入后用 `playerEnter` 或 `playerFirstEnter`。
- `event.level` 对应本次检查的区域，`event.destinationLevel` 和 `event.destination` 是预定目标维度和方块坐标。`event.reason` 为 `move` 或 `teleport`。持续顶着边界可能重复触发，聊天提示应限频。
- `zone.trust(uuid字符串)`、`untrust(uuid字符串)` 和 `bypassTag('builder')`、`removeBypassTag('builder')` 管理区域豁免。玩家标签使用原版 `/tag`，与区域标签分开。豁免跳过该区域针对操作人的规则和上述两个前置事件，受伤时按攻击者判断。爆炸、刷怪及无玩家来源的伤害仍按区域规则处理。
- **防止困住玩家**。启用禁出前先留好通道。管理员可用 `/tag 玩家名 add zonejs_bypass` 临时跳过所有区域对该玩家的操作限制和前置事件，脱困后执行 `/tag 玩家名 remove zonejs_bypass`。管理员身份本身没有自动豁免。

### 范围和验收

进出拦截覆盖玩家步行、客户端控制的载具移动包和常用服务端玩家传送入口，按起终点所在方块比较。两端均在区外的快速穿越、登录或重生、直接改坐标、外力推动等情况不保证拦截。其他模组直接写方块或绕过 NeoForge 事件时，保护规则也可能不生效。

传送被拒时部分命令仍可能显示成功，传送门冷却也可能已经开始。末影珍珠落点被拒会消耗珍珠。玩家传送返回空值时跳过后续摔落伤害和音效，包括其他模组导致的空返回。

1. 在大厅与北门分别尝试破坏、吃面包和拉弓。两处都不能破坏，北门可以拉弓。
2. 站在城堡外分别尝试步行、骑乘、传送进入。加上通行标签后重试，检查成功进入后才发放首次奖励。
3. 在受保护村庄边缘引爆 TNT，检查区内外方块及实体。用两名玩家分站边界两侧测试近战和弓箭。
4. 重启后检查已生成村庄的规则和豁免。测试禁出和紧急绕过后清除绕过标签。

## 0.5.0 父子区域、移动与定时任务

以下示例放在 `kubejs/server_scripts/zone_dynamic.js`。时间使用游戏刻，正常刻速下 20 刻约为 1 秒。已有区域在升级后默认没有父级、跟随目标或定时任务。

### 管理城堡和北门

沿用前面的坐标，给北门指定父区域。大厅停用后，北门的规则和进出检测也会暂停。大厅重新启用时，北门恢复自己原有的开关状态。

```js
ServerEvents.loaded(event => {
    const level = event.server.overworld()
    const hall = Zones.getOrCreate(level, 'castle', -32, 50, -32, 31, 90, 31)
    const gate = Zones.getOrCreate(level, 'gate', -2, 64, -32, 2, 70, -28)
    gate.setParent(hall).setPriority(20)
    console.info('Castle children=' + hall.getChildren().size())
})
```

- `setParent(zone)` 设置或更换父区域，`detachParent()` 解除关系。只接受同一维度中的有效实例，拒绝自引用和循环。一个区域最多有一个直接父级。
- `getParent()` 没有父级时返回 null。`getRoot()` 返回最上层区域。`getChildren()` 返回直接子级快照，`getDescendants()` 逐层返回所有后代。同层的兄弟区域按通常的区域顺序排列。
- `isEnabled()` 读取自身开关，`isActive()` 还会检查祖先和跟随目标是否可用。父级状态引起的激活或停用，事件的 `reason` 为 `parent`。
- 父子关系用于组织和控制启停。各自的坐标、优先级、规则、标签、NBT 和定时器独立。父区域移动时子区域保持原坐标，保护规则仍按实际重叠位置判断。
- 删除或到期移除父区域时，直接子级解除父子关系并保留自身数据。父子双方都持久化时才会保存关联。临时父级消失后，持久化子级会成为独立区域。

### 随玩家移动的临时保护区

玩家首次进入大厅后，生成一个 30 秒的保护区。区域中心高于玩家脚下一格，区内所有生物和玩家都免受伤害。到期前 5 秒通知区内玩家，最后自动移除。示例使用独立的定义 ID，多个玩家同时进入时各有一个实例。

```js
ZoneEvents.playerFirstEnter('castle', event => {
    const player = event.player
    const x = player.getBlockX()
    const y = player.getBlockY()
    const z = player.getBlockZ()
    Zones.temporary(event.level, 'welcome_aura', x - 3, y - 1, z - 3, x + 3, y + 3, z + 3, 600)
        .follow(player, 0, 1, 0)
        .setPriority(100)
        .allowDamage(false)
        .setTimer('warning', 500)
})

ZoneEvents.timer('welcome_aura', event => {
    if (event.timerId != 'warning' || !event.zone.isActive()) return
    const players = event.zone.getPlayers()
    for (let i = 0; i < players.size(); i++) {
        players.get(i).tell('临时保护还有 5 秒结束')
    }
})
```

| API | 行为 |
| --- | --- |
| `zone.moveBy(dx, dy, dz)` | 相对移动，整体平移所有结构部件并保留部件之间的空隙 |
| `zone.moveTo(x, y, z)` | 移动到指定中心方块。偶数边长使用中间两个坐标中较小的一个 |
| `zone.follow(entity)`、`zone.follow(entity, dx, dy, dz)` | 立即绑定同维度实体，使中心对准其脚下方块加偏移 |
| `zone.stopFollowing()` | 解除绑定，保留最后的边界 |
| `zone.isFollowing()`、`zone.getFollowTargetUuid()` | 查询绑定状态和目标 UUID，未绑定返回空字符串 |
| `zone.isWaitingForTarget()` | 目标不可用或偏移超出整数坐标范围时为 true |

每个维度刻开始时按 UUID 查询已加载的目标。玩家离线、死亡、目标卸载或跨维度后，区域保留最后的坐标并暂停生效。相同 UUID 的实体回到原维度后自动恢复。不会强加载区块或把区域迁移到另一个维度。持久化区域保存绑定和偏移。需要长期固定位置时先解除绑定。

跟随目标暂时消失和恢复时，实际停用或激活的原因为 `targetMissing` 和 `targetFound`。改变绑定或父级触发 `changed`，原因为 `follow` 或 `parent`。移动改变方块范围时触发 `changed`，原因为 `bounds`。边界移过静止玩家后由普通进出事件通知，玩家的移动前置事件无法阻止区域本身移动。

跟随开销随绑定数增加，复杂结构平移还需同步每个部件。常规区域移动只刷新新旧范围附近的缓存，超大范围会让整维度的位置缓存失效。避免给大量结构绑定移动目标，或在每次 `bounds` 回调中遍历全部区域。永久消失的目标建议用寿命或 `stopFollowing()` 清理绑定。

### 寿命和定时器

下面的示例在每个新生成的受保护村庄中启动一个周期任务。每分钟检查一次是否有人，累计 10 次有人时取消任务。沿用 0.4 的 `protected_village` 结构定义。修改脚本后，新创建的区域才会执行 `created`。

```js
ZoneEvents.created('protected_village', event => {
    event.zone.setInterval('occupied_check', 1200)
})

ZoneEvents.timer('protected_village', event => {
    const zone = event.zone
    if (event.timerId != 'occupied_check' || !zone.isActive() || zone.getPlayerCount() == 0) return
    if (zone.increment('occupied_samples', 1) >= 10) zone.cancelTimer(event.timerId)
})
```

- `Zones.temporary(level, id, x, y, z, x2, y2, z2, ticks)` 每次新建一个不写入存档的实例，`created` 原因为 `temporary`。即使尚未到期也不会跨重启保留。`getOrCreate` 只复用持久化手动区域。
- `zone.expireAfter(ticks)` 从现在起重新计算寿命，不改变持久化属性。结构定义也能链式调用 `.expireAfter(ticks)`，配合 `.persistent(false)` 可以生成临时区域。实例的 `clearExpiry()` 清除到期时间，`getRemainingTicks()` 返回剩余刻数，未设置时为 -1。
- `setTimer(id, ticks)` 设置一次性任务，`setInterval(id, ticks)` 每隔指定刻数触发一次。时间必须为正整数，名称不能为空。同一区域的同名任务互相替换，各实例之间互不影响。
- `getTimerIds()` 列出当前任务名，`getTimerRemaining(id)` 读取剩余刻数，没有任务时为 -1。`cancelTimer(id)` 返回是否取消成功。移除区域时自动清除全部任务。
- `ZoneEvents.timer` 提供 `event.timerId` 和 `event.interval`，一次性任务的间隔为 0。周期任务在执行监听前先排好下一次，允许在回调中修改或取消。一次性任务触发前已从列表移除。
- `ZoneEvents.expired` 在区域自动移除前触发。此时仍能读取区域数据，可调用 `expireAfter` 续期或 `clearExpiry` 保留区域。未续期时，后续离开与移除事件的原因为 `expired`。直接调用 `remove()` 不会触发到期事件。寿命和普通任务同刻到期时，先处理寿命。
- 两个新事件均支持全局、定义 ID 和 `#标签`。按维度游戏时间在刻末处理，服务器关闭期间不计时。持久化区域会保存任务及到期时间，重启或重载后由当前脚本接收事件。错过多个周期只触发一次。停用、父级关闭或等待目标时，寿命和任务继续计时，业务逻辑需要暂停时在监听中检查 `isActive()`。

例如让一处设置了寿命的营地在有人时自动延长 10 秒。

```js
ZoneEvents.expired('camp', event => {
    if (event.zone.getPlayerCount() > 0) event.zone.expireAfter(200)
})
```

### 游戏内验收建议

1. 大厅和北门建立关系并重启。停用大厅后北门也应暂停。删除大厅后检查北门 UUID 和自定义数据仍在。
2. 两名玩家分别触发临时保护，移动经过静止的另一人。检查进入、离开、倒计时提示和到期移除。
3. 跟随目标离线或前往其他维度，确认原地不再提供保护。寿命内返回原维度后检查恢复。
4. 设置一个持久化周期任务和一个临时区域，在任务触发前重启。周期任务应接着计时，临时区域应消失。

## 0.6.0 管理指令、选区和边界预览

所有管理指令使用 `/zonejs`，要求原版权限等级 2 或更高。在聊天栏输入 `/zonejs help` 查看分类。以下 `<uuid>` 指当前维度中的区域实例 UUID，支持 Tab 补全，点击消息里带下划线的 UUID 可复制。定义 ID 和名称允许重复，不能用来代替 UUID。

### 创建第一个保护区

1. 执行 `/zonejs wand`，主手拿普通木棍。右键方块选第一点，潜行右键另一个方块选第二点。两个角点都算在选区内。木棍模式会拦截对方块的右键操作，再次执行同一命令可关闭并保留选点。
2. 执行 `/zonejs selection` 检查坐标、尺寸和黄色线框。选错时重新点击对应角点即可。
3. 执行 `/zonejs create spawn` 创建持久化区域，点击返回的 UUID 复制。每次创建都会生成新实例。
4. 将下列命令里的 `<uuid>` 替换成复制的值。`rule` 命令的规则键区分大小写，见 0.4 的规则表。
5. 执行 `/zonejs clear` 退出选区模式并清空预览，已创建的区域仍保留。

```text
/zonejs name <uuid> 出生点
/zonejs tag <uuid> add safe
/zonejs priority <uuid> 50
/zonejs rule <uuid> blockBreak deny
/zonejs rule <uuid> pvp deny
/zonejs show <uuid>
/zonejs debug
```

也可以完全使用指令选点，无需木棍。省略位置时使用指令执行位置，坐标支持相对值。

```text
/zonejs pos1 ~-8 ~-2 ~-8
/zonejs pos2 ~8 ~6 ~8
/zonejs selection
/zonejs create training_ground
```

### 指令清单

| 子命令 | 用途 |
| --- | --- |
| `help` | 查看命令分类和 UUID 复制说明 |
| `list [页码]` | 当前维度全部区域，按区域优先顺序排列，每页 8 条，页码从 1 开始 |
| `here [页码]` | 列出执行位置覆盖的区域，包括停用区域 |
| `info <uuid>` | 查看边界、来源、人数、到访数、状态、寿命、父子关系、跟随目标、标签、定时器和本区通用规则 |
| `debug [x y z]` | 列出指定方块处每条生效的通用规则和决定它的区域，考虑执行玩家的豁免。控制台按无玩家豁免处理 |
| `wand` | 切换普通木棍选区模式，不发放或消耗物品 |
| `pos1 [x y z]`、`pos2 [x y z]` | 设置第一点或第二点，无需开启木棍模式 |
| `selection` | 显示完整选区的尺寸和边界 |
| `create <定义ID>` | 用选区创建持久化区域，触发普通手动建区事件 |
| `safe <uuid>` | 查询当前已加载范围内的候选安全落点，不会传送玩家 |
| `show <uuid>`、`hide` | 预览指定区域或提前结束预览 |
| `clear` | 清除个人选点，关闭木棍模式和预览 |
| `name <uuid> <名称>` | 修改显示名称，支持中文和空格 |
| `tag <uuid> add <标签>`、`tag <uuid> remove <标签>` | 增删区域标签，标签前不写井号 |
| `priority <uuid> <整数>` | 修改重叠优先级，数值越高越优先 |
| `active <uuid> true`、`active <uuid> false` | 设置自身开关，实际生效还受父级和跟随目标影响 |
| `rule <uuid> <规则键> allow/deny/clear` | 末尾三选一，分别为允许、拒绝和清除本地设置。清除后其他区域的规则可能重新生效 |
| `resize <uuid> confirm` | 用当前选区替换边界。保留 UUID、数据和来源，原结构部件并集或自定义形状会被替换为单个长方体。仍在跟随的区域将继续跟随目标 |
| `delete <uuid> confirm` | 永久删除此实例、数据和任务。直接子区域解除关联并保留，世界方块不变 |

`resize` 和 `delete` 省略 `confirm` 时只给出确认提示。选区、木棍和预览操作需要当前维度中拥有管理权限的玩家执行。选点按玩家隔离，切换维度或退出时清理。管理权限不会自动豁免保护规则。

`debug` 只解释指定位置的一般规则。检查跨边界 PVP 和传送时要分别查看两个端点。单件物品例外、爆炸等无操作人事件及脚本取消仍按 0.4 的具体判定执行。

### 在服务端脚本中显示边界

把以下示例放入 `kubejs/server_scripts/zone_preview.js`。带 `safe` 标签的区域在玩家进入时向该玩家显示边界。这里由服务端脚本指定接收者，普通玩家也可以看到，管理指令权限不变。

```js
ZoneEvents.playerEnter('#safe', event => {
    Zones.preview(event.player, event.zone)
})
```

- `Zones.preview(player, zone)` 显示同维度内有效实例的线框，成功发送返回 true。实例已删除、维度不匹配或客户端不支持预览时返回 false。
- `Zones.hidePreview(player)` 立即隐藏该玩家当前的预览。
- `Zones.getSelection(player)` 返回管理员的完整选区快照。可通过 `minX()`、`minY()`、`minZ()`、`maxX()`、`maxY()`、`maxZ()` 读取方块坐标。选点不完整或权限不足时返回 null。

预览要求客户端支持 ZoneJS 的预览网络通道。每名玩家一次显示一个预览，持续 400 个玩家刻，正常刻速下约 20 秒。新预览覆盖旧预览。黄色表示选区，青绿色表示正在生效的区域，红色表示未生效。线框使用原版深度测试，可能被方块遮挡。

区域预览每 5 个玩家刻检查一次变化，边界或生效状态不变时不重复发送。部件模式会逐个绘制部件框，超过 256 个部件只预览整体外框。这个限制只影响显示，实际保护和进出检测仍按部件并集判断。

### 游戏内验收建议

1. 两名管理员分别选点，检查选区互相独立。用木棍右键箱子，应当只选点，不打开箱子。关闭选区模式后再测试正常交互。
2. 创建重叠区域，在高优先级区域设置 `blockBreak allow`，低优先级区域设置 `blockBreak deny`。在交界处用 `debug` 核对决定规则的 UUID，再清除高优先级设置。
3. 预览一个跟随区域，移动目标、停用区域、等待结束。观察线框位置和颜色，确认其他玩家看不到该预览。
4. 对测试区域执行不带 `confirm` 的改界和删除命令，确认数据不变。再用测试存档检查确认后的效果。

## 0.7.0 形状、组合区域和安全落点

`Zones.sphere`、`cylinder`、`polygon` 和 `box` 先构造形状。只有调用 `Zones.create(level, id, shape)` 才会注册实例，`created` 回调看到的是完整形状。所有判定使用整数方块坐标并包含边界。球半径为 0 时只含中心方块。

下面的服务端脚本创建一座环形竞技场，再接一段凹多边形通道。先合并，最后挖去内圈，避免通道重新填上空洞。脚本用定义 ID 防止重启时重复创建，适用于同维度内只需要一座此类竞技场的情形。

```js
ServerEvents.loaded(event => {
    const level = event.server.overworld()
    if (!Zones.byId(level, 'ring_arena').isEmpty()) return
    const arena = Zones.cylinder(0, 0, 24, 60, 88)
    const corridor = Zones.polygon(64, 71, [18, -3, 38, -3, 38, 12, 32, 12, 32, 3, 18, 3])
    const hollow = Zones.cylinder(0, 0, 8, 60, 88)
    Zones.create(level, 'ring_arena', arena.union(corridor).subtract(hollow))
        .setName('环形竞技场')
        .addTag('arena')
        .allowBlockBreak(false)
        .allowPVP(true)
})
```

| 调用 | 含义 |
| --- | --- |
| `Zones.box(x1, y1, z1, x2, y2, z2)` | 长方体形状，两个角点可颠倒 |
| `Zones.sphere(x, y, z, radius)` | 三维球体，按到中心的直线距离判断 |
| `Zones.cylinder(x, z, radius, minY, maxY)` | 底面为圆的竖直圆柱，前两个参数是 X、Z |
| `Zones.polygon(minY, maxY, [x1,z1,x2,z2,...])` | 多边形竖直拉伸，支持凹多边形。按顺序给出 3 至 256 个顶点，自动闭合，不能重复首点、自交或退化成直线 |
| `shape.union(other)`、`shape.subtract(other)` | 返回并集和差集。差集剔除右侧形状的全部方块，包含其边界。结果为空时拒绝创建 |
| `shape.contains(x,y,z)`、`shape.intersects(other)` | 判断是否包含方块，或两个形状是否有共同方块 |
| `shape.getType()`、`shape.getBounds()` | 读取类型和外包盒。差集的外包盒沿用左侧形状，可能包含被挖掉的方块 |
| `zone.getShape()`、`zone.getShapeType()` | 获取形状快照和区域类型。结构部件区域类型为 `pieces`，其快照将部件合并为并集 |
| `zone.setShape(shape)` | 替换边界并更新索引，保留 UUID、规则、来源和数据。用 `setBounds` 或 `/zonejs resize` 会改成长方体 |

组合形状只保存几何快照。移动或删除源区域不改变组合结果，创建组合区域也不会删除源区域。若原区域仍启用，其保护规则依然独立生效。区域实例可用 `zoneA.getShape().subtract(zoneB.getShape())` 做快照组合。形状树最多 24 层、8191 个节点，批量合并时建议分组配对，避免过深的连续链式调用。

`Zones.at`、`Zones.within`、`Zones.nearest`、`Zones.intersecting`、距离、进出事件和保护规则均按实际方块范围判定。移动和跟随会整体平移组合形状。预览显示构成形状的辅助线，紫色表示扣除部分，形状交叠处仍可看到各自的轮廓。超过 32 个基础形状的组合仅显示外框。

### 随机方块和安全落点

```js
ZoneEvents.playerFirstEnter('ring_arena', event => {
    const pos = event.zone.randomSafePos(48)
    if (pos != null) {
        event.player.tell('可站立位置 ' + pos.getX() + ', ' + pos.getY() + ', ' + pos.getZ())
    }
})
```

- `zone.randomPos()` 或 `zone.randomPos(attempts)` 在形状内取一个方块，不检查地面、区块或碰撞。
- `zone.randomSafePos()` 或 `zone.randomSafePos(attempts)` 返回普通站立玩家的候选脚部方块，失败返回 null。两种方法默认尝试 32 次，可传 1 至 128。按列抽取和部件抽取不保证所有方块等概率。
- 安全查询只检查已加载的区块，每列最多检查 64 层。脚下需有稳固支撑，脚部和头部需为空气，还会检查碰撞、建筑高度、世界边界、流体和岩浆块等常见危险。区域判定按脚部方块执行。查询不会传送玩家，也不会自动绕过传送和进出规则。
- `/zonejs safe <uuid>` 查询候选位置。`/zonejs info <uuid>` 会显示区域形状类型。用于传送时建议取 X、Z 加 0.5 的方块中心，并在使用前确认环境仍符合要求。
- 极薄的差集、跨度很大的稀疏区域、未加载的区域可能在尝试次数内找不到落点。自定义伤害方块、生物袭击、后续方块变化不在安全保证范围内。避免在大量实体的每刻事件中反复查询安全落点或做复杂区域相交运算。

测试环境、负载和优化结果见 [0.7.0 测试记录](TESTING-0.7.0.md)。

## 0.8.0 随结构保存区域

结构方块保存时会把区域快照写入结构文件的 `zonejs:zones` 字段。安装 ZoneJS 的服务器放置该模板时会自动恢复区域，无须注册 `.template(id)` 或另外分发原世界的区域存档。旧模板需要在有原区域的世界中重新保存一次。

### 保存和放置

1. 用 `/zonejs wand` 选中房间，再执行 `/zonejs create room`，或用脚本创建区域。按需设置名称、标签、规则和自定义数据。
2. 用结构方块框住整座建筑，确保房间区域的外框完全在保存范围内。将结构命名为 `zonejs:house8` 并保存。区域与“包含实体”选项无关。
3. 用结构方块加载，或在空旷处执行 `/place template zonejs:house8 32 80 32 clockwise_90 front_back`。区域会跟着建筑平移、旋转和镜像。使用该模板的自然生成结构也会恢复区域。

这里只处理原版结构模板的保存和放置流程。`/clone` 等直接复制方块的操作不会复制区域。已经配置的 `.template(id)` 仍会按定义独立建区，若只需要内嵌区域，请移除对应的额外建区定义。

### 哪些数据会带走

| 内容 | 保存结果 |
| --- | --- |
| 持久区域 | 默认导出完整落在保存范围内的区域，包括停用的区域。跨界区域和非持久区域跳过，不裁剪 |
| 边界和层级 | 保留组合形状、结构部件和已导出的直接父子关系。直接父区缺席时，子区作为根区域恢复 |
| 配置 | 保留定义 ID、名称、标签、优先级、自身启用状态、保护规则、物品限制和标签豁免 |
| 自定义 NBT | 深拷贝 `getPersistentData()`，各副本独立。脚本自行存入的坐标、UUID 等值保持原样 |
| 实例状态 | 新建区域分配新 UUID。玩家数据、探索记录、个人信任名单、剩余寿命、定时器及跟随目标不导出。跟随区域只保留保存时的位置 |

**分享模板前请检查自定义 NBT。** 脚本写入的私人数据也会进入文件。保存前可调用 `zone.setTemplateExport(false)` 排除该实例，`zone.setTemplateExport(true)` 恢复导出，`zone.isTemplateExportEnabled()` 查询开关。开关随区域存档，改动后触发原因是 `templateExport` 的 `changed` 事件。关闭父区导出不会自动排除子区。已保存的文件需要重新保存才会更新。

### 副本与事件

在同一维度，按模板来源、变换后的原点与方向、模板内序号和定义 ID 去重。分区块生成、原地同方向重复放置和重启后再次放置都会复用匹配的区域，保留已有数据。换位置或改变实际朝向会产生独立副本。修改源区域不会同步到已放置的副本。

恢复在服务器主线程排队执行。所有新区域的父子关系建立后，每个新实例先触发 `created`（`event.reason` 为 `embedded`），仍存在的实例再触发 `structureGenerated`。需要操作副本时，可在 `kubejs/server_scripts` 中监听事件。

```js
ZoneEvents.structureGenerated(event => {
    const zone = event.zone
    if (zone.getSourceType() !== 'embedded') return
    console.info('Embedded zone ' + zone.getName() + ' from ' + zone.getSourceId())
})
```

`getSourceId()` 返回模板 ID，匿名模板使用 `zonejs:anonymous/<模板标识>`。`getSourceAnchor()` 包含变换后的原点、方向和区域序号。

### 验证记录

在 1.21.1 NeoForge 独立服务端验证了结构方块存盘和加载、清缓存后用指令放置、重启去重及副本数据隔离。另在雪屋自然生成测试中替换顶部模板，得到 1 个大厅和 2 个子区域。使用非零旋转中心，对 4 种旋转和 3 种镜像逐格核对，长方体、组合形状和多部件区域共 78,624 次判定与原版坐标变换一致。

## 0.9.0 给指定的结构 NBT 附加区域

已有的原版、模组或数据包模板可以直接绑定，原文件无需修改或重新保存。把下面的脚本放入 `kubejs/startup_scripts/zone_templates.js`，完整重启游戏或服务器。示例给每座雪屋的顶部模板附加两个区域，整座雪屋顶部禁用 PVP，指定房间另设破坏保护。

```js
ZoneEvents.definitions(event => {
    event.create('igloo_area')
        .templateFile('data/minecraft/structure/igloo/top.nbt')
        .name('雪屋')
        .allowPVP(false)

    event.create('igloo_room')
        .templateFile('minecraft:igloo/top.nbt')
        .localBox(1, 1, 2, 3, 3, 5)
        .name('雪屋内室')
        .tag('room')
        .priority(50)
        .allowBlockBreak(false)
})
```

### 文件路径与模板 ID

| 写法 | 对应模板 ID |
| --- | --- |
| `.templateFile('data/minecraft/structure/igloo/top.nbt')` | `minecraft:igloo/top` |
| `.templateFile('minecraft:igloo/top.nbt')` | `minecraft:igloo/top` |
| `.templateFile('generated/zonejs/structure/house8.nbt')` | `zonejs:house8` |
| `.template('zonejs:house8')` | `zonejs:house8` |

26.1.2 数据包和模组内用 `data/<命名空间>/structure/<路径>.nbt`，世界目录下用 `generated/<命名空间>/structure/<路径>.nbt`。两处均为单数，脚本仍接受旧版存档路径中的 `structures`。支持正斜杠和反斜杠，建议在 JS 里用正斜杠。

`templateFile` 在启动时把路径转换成模板 ID。它不读取任意磁盘文件，也不区分提供同一 ID 的不同资源包。实际匹配的是游戏最终加载的具名模板。脚本不检查文件是否存在，路径写错时可以用 `/place template` 的模板 ID 补全核对。

### 局部范围与触发条件

- 省略 `localBox` 时覆盖整个模板。指定 `localBox(x1, y1, z1, x2, y2, z2)` 时，以模板保存范围的最小角为 `(0, 0, 0)`，两端均包含，旋转和镜像跟随模板。可以用负坐标或超出模板尺寸的坐标覆盖门外等位置。若有 `expand`，它在变换后沿世界坐标轴扩展。
- `template` 和 `templateFile` 都能配合 `localBox`。每条定义只有一个局部框，重复设置取最后一次。多个房间请用不同的 `event.create(...)` 定义 ID。局部框不能与结构、拼图池、地物来源或部件模式混用。
- 通过原版模板流程自然生成、结构方块加载、指令放置时生效。旧区块不会自动补建。匿名模板、直接写入方块的操作无法按文件名匹配。若模板已有 0.8 的内嵌区域，两种来源各自建区。
- 脚本附加的区域在 `ZoneEvents.structureGenerated` 中的来源类型为 `template`，`zone.getSourceId()` 是模板 ID。局部框按维度、定义 ID、模板 ID、变换后的原点和方向去重，原地同方向重复放置不会重置已创建的区域。

可在空旷且已加载的位置执行 `/place template minecraft:igloo/top 48 100 48 clockwise_90 front_back`。上述内室应覆盖 `(43, 101, 45)` 到 `(46, 103, 47)`。

## 0.10.0 模板查询、区域复制和交互事件

下列 API 用于 `kubejs/server_scripts`。

| 调用 | 说明 |
| --- | --- |
| `Zones.byTemplate(level, 'minecraft:igloo/top')` | 同一模板的脚本区域和内嵌区域，类型分别为 `template` 和 `embedded` |
| `Zones.byTemplateFile(level, 'data/minecraft/structure/igloo/top.nbt')` | 路径格式与 `templateFile` 一致 |
| `zone.getEntities()`、`zone.getEntityCount()` | 按脚下方块和实际形状查询已加载非玩家实体，无需注册实体进出事件 |
| `zone.copyBy(dx, dy, dz)` | 平移复制单个区域，返回新实例 |
| `Zones.copy(level, zones, dx, dy, dz)` | 批量复制同一维度的区域，按输入顺序去重并返回副本列表 |

复制只影响区域，不复制方块。保留定义 ID、名称、优先级、标签、形状、部件、通用规则、自定义 NBT、组内父子关系、自身启用状态、剩余寿命、持久化和导出开关。未选中的父级会断开。每份副本分配新 UUID，来源为 `manual`，触发 `created`，原因是 `copy`。不带走玩家记录、个人信任、跟随或定时任务。避免在无筛选的 `created` 回调中再次复制副本。

```js
ZoneEvents.blockBreak('#dungeon', event => {
    if (!event.player.entityTags().contains('builder')) event.cancel()
})

ZoneEvents.zoneCollisionStart('igloo_room', event => {
    if (event.otherZone.hasTag('danger')) event.zone.increment('alerts', 1)
})
```

- `blockBreak`、`blockPlace`、`blockInteract`、`entityInteract` 按目标位置 `event.pos` 判定。静态规则先检查，通过后按优先级向生效且未豁免的区域派发，调用 `event.cancel()` 阻止操作。
- 方块事件提供 `event.blockState`。破坏、右键方块和右键实体提供 `event.hand`、`event.item`，空手也会触发。实体交互另有 `event.target`，精确和普通交互可能先后触发。多方块放置逐格触发，取消一格会撤销整次放置。
- `zoneCollisionStart`、`zoneCollisionEnd` 在维度刻末比较两个生效区域是否共用方块，原因分别是 `overlap`、`separated`。首次采样含已有相交。停用或删除也可触发分离。每对从双方各发一次，`event.zone` 是当前一侧，`event.otherZone` 是对方。只需一侧时按定义 ID 筛选。回调中的移动在下一刻结算。
- 无碰撞监听时不维护相交关系。大量重叠区域会产生大量配对，实体查询也应避免逐刻遍历大范围。
