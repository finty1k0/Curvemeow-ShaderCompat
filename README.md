# Curvemeow Shader Compat 0.2.1

Curvemeow 取自 **Curve Mesh Overlay Workspace**（Curve 加上后三个单词的首字母）。

> 代码由 AI 辅助编写。
>
> **当前为测试版本，请谨慎使用并注意备份存档数据。**
>
> This code was written with AI assistance.
>
> **This is a beta release. Use it with caution and back up your Minecraft worlds.**

在 Minecraft 1.20.1 Forge 客户端加载光影时，根据 TOML 规则在内存中替换着色器代码和属性。原始 ZIP、目录里的光影源码和玩家的光影选项保持原样。每次 Oculus 加载光影时重新选取规则，正常绘制时不会检索源码。

## 安装

把 `curvemeow-shader-compat-0.2.1.jar` 放入客户端实例的 `mods/`，搭配 Curvemeow、Embeddium 和 Oculus，直接选用原始光影包。不要同时安装旧开发版。无需安装到服务器，无需生成配置。光影规则和 NeoVoxy 联动可以独立运行。仅使用光影修复时可不装 Curvemeow 和 NeoVoxy。仅使用远景联动时可不装 Oculus。

实测环境为 Forge 47.4.17、Embeddium 0.3.31、Oculus 1.8.0、Intel Arc Graphics。其他版本的内部方法可能不同。

## NeoVoxy 精细远景

用 Forge 1.20.1、Embeddium、Curvemeow 0.5.5、[NeoVoxy Forge 客户端](https://github.com/NHblock-Johnsnow/neo-voxy-multiversion) 和本模组联用。测试版本为 NeoVoxy 0.4.0-beta.2，依赖其 MDIC 渲染路径和远景绘制钩子。该 JAR 不含 NeoVoxy 的类、资源、源码或嵌套 JAR，用户需分别安装。其他分支的 Voxy 不保证兼容。

1. 在 NeoVoxy 中启用渲染，选择较高的渲染质量。验证时使用最高档，`sub_division_size` 为 28。需要光影时使用兼容 Voxy 的光影包。世界曲率请保持关闭。
2. 首次使用 0.2.1 时，让建筑进入一次正常视距以建立缓存。以后可直接从远处进入世界。当 NeoVoxy 对该区域绘制最高精度 **LOD0** 时，切面、体素形状和贴纸可见。更粗层级继续使用 NeoVoxy 的原模型。可见范围由实际 LOD 选择决定，与屏幕分辨率、视角和质量设置有关。
3. 日志中的 `[CMSC] NeoVoxy LOD0 hook installed` 表示已注册，`Curvemeow LOD0 batches submitted` 表示开始提交兼容绘制。传入 JVM 参数 `-Dcmsc.disableLod=true` 可独立关闭该功能。

**数据和限制**

- **独立磁盘缓存**　ShaderCompat 仅在客户端游戏目录 `.curvemeow/lod/v1/<世界哈希>/` 写入自己的压缩文件，不读写 NeoVoxy 的数据库和索引，不扫描区块存档，不请求未加载区块。默认开启。传入 JVM 参数 `-Dcmsc.disableLodDisk=true` 可禁用磁盘读写，保留本次会话的内存兼容。
- 单机以存档绝对路径区分存档，联机以服务器地址和玩家 UUID 区分。再结合维度及 NeoVoxy 提供的世界标识计算哈希。标识不可用时只使用内存。移动存档或更换服务器地址后需要重新积累。服务器更换地图且沿用相同标识时，可在退出游戏后清除上述缓存目录。
- 只保存客户端已同步的形状、贴纸、方块 ID 和光照，不保存编辑历史、分组或显卡纹理地址。重进后按相机所在区段优先从近到远读取，用当前资源包重新烘焙。缓存仅用于渲染，不修改世界碰撞或本体数据。服务器重新同步时立即替换旧数据，空快照会删除对应文件。远处离线发生的修改，在下一次正常同步前可能仍显示为旧版本。
- 每个世界哈希目录最多 8192 个区块、256 MiB，按写入时间淘汰旧记录。单区块最多 8192 个特殊方块，压缩前 MPD 最多 16 MiB，压缩后文件最多 4 MiB。损坏或超限的缓存会被跳过。被淘汰或从未缓存过的区域仍需再次正常同步。
- 每个候选区段为 32³ 格。按相机距离优先，候选范围各轴 ±16 个区段，最多 256 个绘制批次和 150 万顶点，每帧最多重建 2 个区段。没有对应模型、等待上传或超预算的格子继续显示普通地形。CPU 快照也有容量限制，较旧的记录可能被淘汰。
- 保留本体生成的三角形、纹理坐标和顶点颜色。远景使用 NeoVoxy 的远景方块着色器和快照光照，亮度和材质特效可能与近景不同。未同步相邻方块的隐藏面，极细的镂空边缘可能有差异。启用地球曲率时停用替换，避免平直网格与弯曲地形错位。

**维护入口**　CellSyncMixin 在本体接收同步后更新 SectionCache。TileMesh 读取本体 Forge 模型，资源重载后重建。NeoHooks 在运行时连接可选的绘制入口。LodShaders 在内存中插入自己的着色器逻辑，LodRenderer 使用区段表和间接绘制命令，让本帧真正绘制的 LOD0 区段启用替换。只有存在已上传三角形的格子才屏蔽原方块，不会改变粗层级网格。此逻辑不经过 TOML 规则。

## 配置来源

以当前 Minecraft 实例的游戏目录为基准，支持以下两个位置。

- 单个文件 `config/curvemeow_shader_compat.toml`
- 目录中的多份文件 `config/curvemeow_shader_compat/*.toml`，只读取第一层

**没有任何外部 TOML 时直接读取 JAR 中的 [defaults.toml](src/main/resources/curvemeow_shader_compat/defaults.toml)。模组不会新建配置目录、复制默认文档或改写用户文档。** 空目录和其他扩展名不算设定文档。

只要有外部 TOML 就完全采用外部规则，先读单文件，再按文件名顺序读取目录中的文件。仅有一份空白或只有注释的文档时，全部修复停用。移走最后一个 TOML 后恢复内置规则。编辑完成后在 Oculus 中重新加载光影或切换光影即可，已编译的画面不会因保存文件而立即改变。

任一文档解析失败、存在重复 ID 或未知字段时，该次加载保持原始光影，不擅自切回内置规则。查找客户端 `logs/latest.log` 中的 `[CMSC]` 可看到配置来源、计划命中的 ID、实际读取的修改路径以及失败信息。

## 写一份规则

一个文件可以有多条独立的 `[[patch]]`。每条规则还可以有多个 `[[patch.edit]]`，可以跨文件。下面示例只包含 Eclipse 和 Continuum 的两个最小修复。若还需要其他内置修复，建议以完整的 [内置规则](src/main/resources/curvemeow_shader_compat/defaults.toml) 为编辑起点。

```toml
[[patch]]
id = "example.layout"
priority = 10
[[patch.edit]]
file = "dimensions/final.fsh"
contains = "cloudShadow"
mode = "tokens"
find = "layout(RGBA8) uniform image2D $name;"
replace = "layout(rgba8) uniform image2D $name;"
expect = 1

[[patch]]
id = "example.lut"
[[patch.edit]]
file = "shaders.properties"
mode = "literal"
find = "InternalLib/Samplers/colorLookup3D.DAT"
replace = "InternalLib/Samplers/colorLookup3D.dat"
```

| 规则字段 | 含义 |
|---|---|
| `id` | 必填，跨文档唯一。可用英文字母、数字、下划线、点和短横线 |
| `enabled` | 默认 true，false 时跳过这组修改 |
| `priority` | 整数，默认 0。高值先匹配，同优先级按读取顺序 |
| `pack` | 默认 `*`。按所选光影名称匹配，区分大小写，支持 `*` 和 `?`，ZIP 名包含扩展名 |
| `gpu` | 可选。OpenGL 厂商和渲染器字符串中应包含的文本，忽略大小写 |

| 编辑字段 | 含义 |
|---|---|
| `file` | 必填，相对光影内部 `shaders/` 的确切路径，用正斜杠，不含外层目录。适用于 Oculus 的 IncludeGraph 源码和 ShaderPack.readProperties 读取的属性文件 |
| `mode` | 默认 `tokens`，按 GLSL 词元查找，跳过空白和注释。`literal` 按原始文本逐字查找，可用于属性、注释及光影指令 |
| `contains` | 可选的原文子串条件，始终区分大小写且保留空白 |
| `find`、`replace` | 必填。支持 TOML 多行字符串，可用空替换串删除命中段 |
| `expect` | 期望的非重叠命中次数，默认 1，范围 1 至 4096 |

在 tokens 模式中，`$name` 捕获一个标识符。同一查找段里重复出现的同名变量必须相同，替换段用同名变量引用。捕获只在这一次命中内有效。匹配区间内的注释和空白随替换段一起更新，区间外保持原文。规则在宏展开前执行，未做语义推断，不识别预处理分支是否生效。literal 模式不解析变量，换行符也必须吻合。

每组修改都针对原始源码计算，不能依赖上一条替换生成的文本。缺少任意文件、条件不符、命中次数不符或与已接受区间重叠时，整组跳过。单份配置最大 1 MiB，单个目标文件最大 4 MiB。规则文件使用 UTF-8，光影源码按 UTF-8 读取，属性与 Oculus 一样按 ISO-8859-1 读取。

若已应用替换后 Oculus 加载失败或管线回退，模组将在当前加载结束后尝试一次不带任何补丁的原包重载。切换选择会取消旧请求。原包自身无法编译时仍可能回退，运行中出现的画面异常不会触发编译重试。

## 内置规则及边界

- Eclipse 修正图像布局关键字大小写。
- Continuum 修正查色表路径大小写。对纹理范围随顶点改变的面改用直接采样，规避错误视差边界。
- Helian 对同类面绕过自定义各向异性采样。两个几何修复都通过插值和屏幕导数判断，不需要关闭全局选项，也可能作用于其他模组的非矩形面。
- Photon 在 GPU 描述包含 `Arc` 时清除 6 号颜色缓冲区并跳过 AO 历史混合，避免重复复制错误。保留当前帧 AO，细节可能出现噪点。

## 独立开发

使用 JDK 17 打开此目录的 Gradle 工程。ForgeGradle 6.0.54、Gradle 8.8、Forge 47.4.0。先在相邻的 `../0` 执行 `.\gradlew.bat classes`，或用 `-PcurveClasses=<目录>` 指定本体编译输出。仅用 compileOnly 读取本体签名，编译无需 NeoVoxy、外部光影、Oculus 或 Embeddium JAR。

```powershell
.\gradlew.bat clean build
```

`rules/` 解析规则和生成替换计划，`mixin/` 连接 Oculus 的通用入口。`client/OculusAdapter` 管理加载线程、属性路径、GPU 查询和 Minecraft 调度，`PackSession` 维护一次加载的替换快照，`ReloadGuard` 控制失败重试。新增同类型修复只需修改 TOML。

当前适配层按 Oculus 1.8.0 的同线程读取方式工作。如果先读源码再拿到属性根目录，当前加载保持原始源码，避免只替换后半段。适配其他加载器时需重新核对读取顺序和线程模型。模组没有独立玩家界面，诊断日志保持英文。TOML 只定义修复规则。
