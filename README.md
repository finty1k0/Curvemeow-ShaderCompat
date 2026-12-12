# CurveMeow Shader Compat 0.1.0

在 Minecraft 1.20.1 Forge 客户端加载光影时，根据 TOML 规则在内存中替换着色器代码和属性。原始 ZIP、目录里的光影源码和玩家的光影选项保持原样。每次 Oculus 加载光影时重新选取规则，正常绘制时不会检索源码。

## 安装

把 [独立 JAR](build/libs/curvemeow-shader-compat-0.1.0.jar) 放入客户端实例的 `mods/`，搭配 CurveMeow、Embeddium 和 Oculus，直接选用原始光影包。不要同时安装旧开发版。无需安装到服务器，无需生成配置。此版本只对接 Oculus 的加载入口，未安装 Oculus 时没有光影处理功能。匹配不依赖 CurveMeow 的类，即使未装本体，装有 Oculus 时仍会匹配规则。

实测环境为 Forge 47.4.17、Embeddium 0.3.31、Oculus 1.8.0、Intel Arc Graphics。其他版本的内部方法可能不同。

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

使用 JDK 17 打开此目录的 Gradle 工程。ForgeGradle 6.0.54、Gradle 8.8、Forge 47.4.0。编译不依赖本体源码、外部光影、Oculus 或 Embeddium JAR。

```powershell
.\gradlew.bat clean build
```

`rules/` 解析规则和生成替换计划，`mixin/` 连接 Oculus 的通用入口。`client/OculusAdapter` 管理加载线程、属性路径、GPU 查询和 Minecraft 调度，`PackSession` 维护一次加载的替换快照，`ReloadGuard` 控制失败重试。新增同类型修复只需修改 TOML。

当前适配层按 Oculus 1.8.0 的同线程读取方式工作。如果先读源码再拿到属性根目录，当前加载保持原始源码，避免只替换后半段。适配其他加载器时需重新核对读取顺序和线程模型。模组没有独立玩家界面，诊断日志保持英文。TOML 只定义修复规则。
