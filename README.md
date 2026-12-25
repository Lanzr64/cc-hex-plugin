# CC Hex Inventory Bridge

适用于 Minecraft 1.20.1 / Forge 47，需要 CC:Tweaked 1.114.0 与 Hex Casting 0.11.1。同一个 JAR 可以装在服务端以提供 `hexIota` API，也可以由玩家选装以使用图案编辑与文件上传界面。

## 客户端图案编辑

进入世界后按默认快捷键 `F9` 打开编辑器。「所有图案映射」按来源 Mod 和手册分类组织图案，可搜索图案名称、目录名称、动作 ID 或转角。点击目录展开，点击图案查看右侧预览。分类沿用 Hex Book 和附属 Mod 的 Patchouli 手册，没有可识别手册条目的图案列在对应来源的「未分类」中。

在「所有图案映射」中输入关键字可添加映射，在「hexMap 编辑」中可搜索、重命名和删除已有映射。回车暂存映射名，点击每行右侧的「删除」暂存删除，再用顶部「保存」统一写入工作区中的 `hexMap`。首次保存使用随包模板，覆盖已有映射前需要确认。映射值只保存转角序列。存在未保存的修改时，退出或切换目录都可选择保存、抛弃或取消。

默认工作区是当前实例中的 `hexcastcompiler` 目录。F9 左上方显示工作区路径，鼠标悬停可查看被截短的完整路径。「选择目录」可更换工作区，选择会保存在当前实例的配置中。「打开目录」会在系统文件管理器中打开工作区。右侧预览使用 Hex Casting 的原生卷轴渲染。使用 Hex Casting 0.11.4 时，按住 `Ctrl` 可以查看从起点到终点的笔顺渐变。

副手拿到对应的远古卷轴时，客户端会记录卓越法术的画法，之后可在编辑器里选用。附属 Mod 即使遗漏卓越法术标签，也会按卷轴中的动作 ID 和实际画法记录，并在 F9 中优先使用记录的画法。记录由当前实例共享，保存在实例的 `hexcastcompiler/learned-patterns.json`，按单人存档或多人服务器地址区分。若服务器用同一地址更换存档，重新持有该服的卷轴即可更新相应记录。快捷键可在 Minecraft 的按键设置中修改。

## 客户端上传文件

打开 CC 电脑或海龟的操作窗口，点击窗口外的「上传文件」按钮，或按默认快捷键 `F8`。上传界面在 F9 编辑器当前工作区内查找 `hexMap` 和 `.hex` 文件。点击目录展开，或搜索文件名和相对路径，选中文件后点击「上传」。首次打开时会创建缺少的默认工作区。

搜索框下方的「记住搜索内容」默认关闭。勾选后，关闭上传窗口或确认上传时会保存当前关键字，下次打开时自动恢复并筛选文件。设置保存在当前客户端实例的 `config/cc-hex-plugin-upload-search.json`，重启游戏后仍然有效。取消勾选后，下次打开会使用空搜索。

文件由 CC:Tweaked 导入到电脑 shell 的当前目录。编译器默认安装到根目录，要更新它的 `hexMap`，先在电脑里执行 `cd /`；如果使用自定义安装目录，则切换到对应目录。同名文件的覆盖确认会出现在电脑终端中。快捷键可在 Minecraft 的按键设置中修改。

点击「上传文件」右侧的「上传 hexMap」，会直接上传当前 F9 工作区根目录中的 `hexMap`。文件缺失或无法读取时会显示提示。空间较小时按钮缩为「↑」和「M」，悬停可查看完整名称。

下方的「自动上传更新 hexMap」默认关闭，勾选状态保存在当前客户端实例中。通过 F9 编辑器保存映射后，工作区会留下 `.hexMap-client-edited` 修改记录。勾选时，每次在文件选择界面确认上传脚本，都会将该工作区的 `hexMap` 排在脚本前面，作为同一批文件交给 CC 原生上传和导入流程。两份文件共同接受大小限制与传输校验，使用 CC 当前目录和覆盖确认。选择 `hexMap` 本身时只上传一次。映射文件缺失时会提示并中止本次上传。

## Windows 桌面编辑器

包含编辑器的 Mod JAR 会在 Windows x64 客户端的 CC 窗口外提供「打开编辑器」，位于「上传文件」下方。编辑器从当前 F9 工作区打开脚本。首次启动时，Mod 会把编辑器解包到该游戏实例的 `.cc-hex-editor` 目录，之后复用缓存。编辑器使用系统的 WebView2 Runtime，缺少时会提示打开微软官方下载页。

构建含编辑器的 JAR 时，在相邻的 `vscode-extension-hexcompiler/desktop` 目录使用 Node.js 和 .NET SDK 依次运行 `npm ci`、`npm run package:win` 和 `npm run bundle:mod`，然后构建 Mod。如果 ZIP 放在其他目录，可用 `gradlew.bat build "-PdesktopEditorZip=D:\path\HexCast-Editor-win-x64.zip"` 指定它。缺少 ZIP 时仍可构建只含 Java 功能的开发版。

## 全局 `hexIota` API

每台 CC 计算机都有全局 `hexIota` API。库存通过相对于电脑的方位名指定：`top`、`bottom`、`front`、`back`、`left`、`right`，例如正上方箱子是 `"top"`。CC:Tweaked 1.114.0 的全局 API 上下文无法取得 `peripheral.getNames()` 中的外设对象，因此本版本通过世界坐标查找紧邻电脑的库存；有线网络名称（如 `"minecraft:chest_0"`）暂不支持。方法不会加到 `peripheral.wrap(name)` 返回的库存对象上。

| 方法 | 返回值 |
| --- | --- |
| `hexIota.readIota(inventoryName, slot)` | Lua Iota 值或按索引排列的列表，失败时 `nil, errorCode` |
| `hexIota.getIotaType(inventoryName, slot)` | 类型 ID，失败时 `nil, errorCode` |
| `hexIota.isIotaHolder(inventoryName, slot)` | 此槽位是否是 Hex Iota 容器 |
| `hexIota.canWriteIota(inventoryName, slot, value)` | `true` 或 `false, errorCode`；不修改物品 |
| `hexIota.writeIota(inventoryName, slot, value)` | `true` 或 `false, errorCode` |

槽位编号与 CC 库存 API 一样从 **1** 开始。无效外设名、未找到外设、非库存外设、库存已卸载和槽位越界会分别抛出 `invalid_peripheral_name`、`peripheral_not_found`、`not_inventory`、`inventory_unloaded`、`slot_out_of_range` Lua 错误。其他常见返回错误码：`empty_slot`、`not_iota_holder`、`empty_iota`、`invalid_iota`、`item_rejected_iota`、`stack_count_not_one`、`inventory_read_only`。写入只支持能安全替换槽位的库存；封印焦点通常会返回 `item_rejected_iota`。

```lua
local iota, err = hexIota.readIota("left", 1)
if iota == nil then error(err) end

local ok, reason = hexIota.writeIota("right", 3, iota)
if not ok then error(reason) end
print("已复制", hexIota.getIotaType("right", 3))
```

从 1.0.12 起，读取的列表递归转换为从 1 开始的 Lua 数组，嵌套列表保留层级。图案返回 `{startDir = "EAST", angles = "qaq"}`，数字和布尔值返回 Lua 基础值，向量返回 `{x, y, z}`，空值和垃圾值分别返回 `{null = true}`、`{garbage = true}`，因此列表里的每一项都有对应的值。其他扩展 Iota 以单项 `{type, snbt}` 表表示。

写入和施法直接接受这些 Lua 值。旧版 `{type, snbt}` 表及写入用的 SNBT 字符串也可继续使用。写入支持基础的 null、garbage、数字、布尔、向量、图案和由这些值组成的列表。无效、稀疏或混合键列表会抛出参数错误。SNBT 输入长度限制为 262144 字符，结构化输入受 Hex Casting 的序列化大小限制。

从 1.0.16 起，库存写入、手持写入和施法共用的解析器接受服务端已注册的所有 Iota 类型，包括嵌套列表中的扩展值。将读取到的 `{type, snbt}` 原样传回即可。实际类型由 SNBT 中的 `hexcasting:type` 决定。找不到对应类型、数据无效或引用失效导致解析失败时，插件会报 `invalid_iota_snbt`，不会提交这次写入。MoreIotas 方块和物品类型仍会校验标识符，避免缺失的注册项变成空气。

多人服请注意，程序也能自行构造 SNBT，调用各模组注册的反序列化逻辑。插件不验证数据是否来自之前的读取。请只在信任玩家和脚本的环境中启用此版本。

### 掌上电脑读写另一只手

从 1.0.5 起，玩家一手拿掌上电脑，另一手拿焦点，即可用 `hexIota` 直接读写 Iota。掌上电脑可以拿在主手或副手，两只手对调后也能继续使用。多人游戏只需服务端安装 `cc_hex_plugin` 即可使用，客户端可以选装本插件以使用编辑和上传功能。

| 方法 | 返回值 |
| --- | --- |
| `hexIota.readOtherHandIota()` | 另一只手中物品的 Lua Iota 值或列表，读取失败时返回 `nil, errorCode` |
| `hexIota.writeOtherHandIota(value)` | 写入成功时返回 `true`，物品拒绝写入时返回 `false, errorCode` |

每次调用都会在服务端确认当前携带这台掌上电脑的在线玩家，并根据这台电脑所在的手确定目标。普通电脑或海龟调用会抛出 `not_pocket_computer`。掌上电脑放在讲台上、掉在地上或不再由在线玩家携带时，会抛出 `pocket_not_carried_by_player`。电脑在背包中但没拿在任何一只手时，会抛出 `pocket_not_in_hand`。另一只手为空时返回 `empty_slot`，普通物品返回 `not_iota_holder`，封印焦点通常返回 `item_rejected_iota`。写入沿用上面的 Iota 格式和类型限制，无效数据会抛出 Lua 错误。

```lua
local iota, err = hexIota.readOtherHandIota()
if iota == nil then error(err) end
print(textutils.serialize(iota))

term.write("请换上要写入的焦点，然后按 Enter。")
read()
local ok, reason = hexIota.writeOtherHandIota(iota)
if not ok then error(reason) end
```

### 掌上电脑施法

`hexIota.cast(spell)` 会以手持掌上电脑的玩家身份执行一个 Iota 列表。`spell` 接受与写入一致的结构化 Lua 列表，也接受旧版 `{type, snbt}` 表。可以直接传入 `readIota()` 或 `readOtherHandIota()` 返回的列表。主副手均可持有掌上电脑，另一只手可以继续拿着焦点。多人游戏只需服务端安装本插件。

```lua
local spell, reason = hexIota.readOtherHandIota()
if not spell then error(reason) end
local ok, failure = hexIota.cast(spell)
if not ok then print(failure) end
```

每次调用从空栈开始，使用玩家当前的施法范围、方块交互权限、媒质和过度施法规则。成功返回 `true`。空列表返回 `false, "empty_spell"`，其他 Iota 返回 `false, "expected_spell_list"`。运行中的失误、媒质不足或未满足卓越法术条件会返回 `false` 和错误码，失误细节仍会由 Hex Casting 显示给玩家。法术失败前已经生效的动作会保留。无效 SNBT 和未注册的 Iota 类型会抛出 Lua 错误，支持的输入类型与写入相同。

## 构建

项目 `libs/` 中的 Hex Casting JAR 仅作开发期 API 依赖。构建时 Gradle 会从 SquidDev Maven 取得 CC:Tweaked API 和 Forge 实现。依照本机环境约定，将 Java 与 Gradle 缓存放在 `D:\ENV`：

```powershell
$env:JAVA_HOME='D:\ENV\jdk\jdk-17.0.20.1+1'
$env:GRADLE_USER_HOME='D:\ENV\gradle-cache'
.\gradlew.bat --project-cache-dir D:\ENV\gradle-project-cache\cc-hex-plugin build
```

产物位于 `build/libs/`。外设需要向 CC 暴露方块实体、库存容器或物品处理器作为目标；无法取得目标的自定义外设会报 `not_inventory`。
