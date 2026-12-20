# PhotoSweep · 相册整理

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

**滑一滑，把几千张照片整理干净。**

PhotoSweep 是一款完全离线的 Android 相册整理工具。它把「整理相册」这件事变成一张待办清单：每个整理任务对应一个相册，你有空就刷几张，右滑保留、左滑删除，进度自动记住，随时接着来。

> 本项目基于 [loopotto/CleanSweep](https://github.com/loopotto/CleanSweep)（GPL-3.0）二次开发，详见文末[开源协议与上游归属](#开源协议与上游归属)。

**当前版本：`v1.3.0`** · [下载最新安装包](https://github.com/AsCrovo/PhotoSweep/releases/latest)

> `v1.3.0` 是自 `v1.2.1` 以来全部更新的正式发布：全新设计了「叠层相框 + 轻盈扫弧」旗舰级应用图标（完整适配 Android Adaptive Icon、Android 13+ Material You 单色主题图标与全密度传统 PNG），并围绕沉稳深海蓝 / 碧青色调精修了首页任务卡片、整理主视口、底部操作栏、总结/跳转面板、设置页与回收站的 Material 3 视觉层级；同时带来队列搜索状态多选与日期区间筛选、项目级目标相册管理、整理页返回栈修复，以及此前未发布的 `v1.2.2` 应用流水线修复。详见 [v1.3.0 特性](#v130-应用图标重设计与全页面视觉精修)。

---

## 核心特性

### 待办清单式的多任务整理

不再是一次性刷完几千张的疲惫长跑。每个相册建一个任务，列表里清楚显示「已处理 x / n」和上次整理时间，进度自动持久化，杀进程、重启手机都不会丢。想整理哪个相册就点哪个。

### 8 种排序方式

按拍摄时间、修改时间、文件名、文件大小，各支持正反两个方向，共 8 种排序。整理旅行照片按时间、清理截图按文件名、找出占空间的大文件按大小，都能对应上。

### 滑动与底部快捷相册一键移入

- **右滑保留，左滑删除**，手滑了随时撤销上一步。
- 底部快捷栏放着你常用的目标相册，点一下图标就能把当前这张直接移进去，不用退出再找路径。
- 还可随时「跳过此项」，把犹豫的照片留到以后再决定。

### 外部增删动态同步 + `新` 角标

你在系统图库或其他 App 里新增、删除、重命名了照片，回到 PhotoSweep 会自动感知并同步队列，不需要手动刷新。新出现的媒体会打上 `新` 角标，一眼就能看出哪些是刚进来的。

### 队列搜索与进度直跳

整理到一半突然想找某个文件名、某个相册或某一天拍的照片？打开「搜索与跳转」，输入关键词即时过滤，也可以直接输入序号跳到第 N 张。不会再为了找一张照片从头翻。

### 双模式安全回收站

删除不等于永久消失。你可以选择照片的去向：

| 模式 | 说明 |
|:--|:--|
| **应用内回收站** | 照片移入 App 自己的回收站，保留 30 天后自动清理，期间可随时还原。 |
| **Android 系统回收站（推荐）** | 走系统 MediaStore 的 trash 机制，由系统负责保留与清理。 |
| **直接彻底删除** | 跳过回收站立即删除，适合清理确认无误的废片。 |

> 从 `v1.2.0` 起，**云同步安全性**成为默认：在 Android 11+ 上默认使用「系统回收站」，每次删除走系统 `MediaStore` 授权，小米云 / Google 相册等云相册不会再把删掉的照片自动回补。详见 [v1.2.0 特性](#v120-云同步防护媒体库原子操作)。

### 与 ACG Image Tracer 跨 App 溯源联动

看到一张想追出处的图？整理时直接点「图片溯源」，PhotoSweep 会把当前这张照片（连同原始文件名）交给姊妹应用 **ACG Image Tracer** 去搜 Booru / Ascii2d 出处，搜完还能一键返回继续整理。两个 App 相互独立、不共享代码，只通过标准 `ACTION_SEND` Intent 通信，PhotoSweep 依旧**没有任何网络权限**。

### 全量中文 UI

所有界面文案、设置项、提示语、错误信息均为简体中文，设置页内还支持关键词搜索，不必翻半天菜单。

### 完全离线

**没有 `INTERNET` 权限**，没有任何网络请求，不收集任何数据，不上传任何照片。所有处理都在你的设备上完成。唯一的对外动作，是你主动点击「图片溯源」时把一张照片通过本地 Intent 交给另一个本地 App。

---

## 版本特性

### v1.3.0：应用图标重设计与全页面视觉精修

这一版是自 `v1.2.1` 以来累积更新的正式发布，既包含品牌识别度与日常整理手感的美学打磨，也包含队列筛选、项目目标相册与导航修复。**数据库升级到 `version = 4`，通过显式 `MIGRATION_3_4` 自动迁移，老版本覆盖安装不丢任何任务、进度与回收站数据。**

#### 全新旗舰级 PhotoSweep 应用图标

- **视觉意象**：以「错落叠放的圆角相框（含晨光山峦取景框）+ 轻盈扫过弧光」取代旧版扫描图标，传达「把杂乱相册轻轻一滑整理清爽」的轻快秩序感。
- **全形态规范适配**：
  - `108dp × 108dp` Adaptive Icon 严格居中于 `66dp × 66dp` 安全区，适配 MIUI / HyperOS Squircle、圆形、圆角方形等系统遮罩；
  - 专为 Android 13+ Material You 主题图标打造带清晰负空间镂空的 `ic_launcher_monochrome.xml` 单色矢量剪影；
  - 同步生成 `mdpi`~`xxxhdpi` 全密度传统位图 `ic_launcher.png` 与 `ic_launcher_round.png`，覆盖安装器与旧版系统视图；
  - 同步衔接启动屏背景色与引导页 / 首页 / 关于页内的品牌徽标展示。

#### 全页面 Material 3 视觉精修

- **配色与 Surface 层级**：对齐新图标的深海靛蓝与碧青点睛色调，统一微调浅色 / 深色 / 更深 / AMOLED 纯黑四套主题的容器层次与轮廓边框，维持高对比度与通透卡片边界。
- **整理主视口（`SwiperScreen`）**：精修相框圆角（`18dp`）、左右滑动边缘光晕与不遮挡主体的小尺寸角落动作印章、视频静音/倍速深色胶囊、顶部非模态横幅与底栏工具区胶囊分组。
- **任务列表 / 总结与跳转 / 回收站 / 设置与引导页**：优化任务卡片状态徽标色阶、总结面板列表卡片与底部按钮分隔线、跳转状态药丸随应用暗色主题自适应、删除/移动云同步说明卡片容器，以及回收站预览元数据卡片与关于弹窗品牌展示。
- **环境光背景与叠层卡片**：新增 `AmbientBackdrop` 顶部径向渐变背光（AMOLED 模式下保持纯黑省电）与语义化卡片 / 状态胶囊组件，统一整理、任务列表、总结、回收站、设置与引导页的视觉语言。

#### 整理队列搜索筛选升级（状态多选 + 日期区间）

- **状态多选筛选**：跳转与搜索面板新增未处理 / 已保留 / 待删除 / 待移动 / 已跳过筛选胶囊，支持多选；计数在应用状态筛选之前统计，选中一个状态不会让其他状态的计数归零。
- **完整日期区间**：支持「按相册日期」与「日历区间」双页签，提供今天 / 近 7 天 / 近 30 天 / 本月 / 今年快捷预设、整月选择与起止日期点选；应用按钮实时显示命中张数。
- **组合规则与定位**：文本搜索、日期区间、状态筛选与「仅外部新增」按 AND 组合，状态之间按 OR 组合；筛选结果仍保留照片在原队列中的真实序号并可直接跳转。
- **折叠式进度工具**：跳转面板的进度滑动条与序号输入可折叠，筛选激活时自动收起；筛选结果包含待删除照片时提示可在回收站恢复（保留 30 天）。
- 新增 `QueueDateRange`、`QueueStatusFilter` 与 `QueueSearchHelper` 纯 JVM 单元测试。

#### 项目级目标相册管理

- **每个项目独立管理**：任务卡片菜单与整理页溢出菜单均可打开「管理目标相册」，添加或删除只属于该项目的底部快捷栏目标相册；添加沿用文件夹搜索 / 新建对话框，自动去重并阻止重复目标。
- **持久化与旧任务兼容**：目标相册保存在新增的 `task_target_albums` 表；旧任务首次打开时从全局收藏目标相册初始化一次，之后刻意清空的列表不会被重新填充。
- **删除安全保护**：删除仍有待移入照片的目标相册前会弹出确认；确认后取消排队的 `PENDING_MOVE`、照片退回待整理队列，只删除目标配置，**不会删除相册文件夹本身**，目标列表与待处理队列的清理在同一事务内完成。
- **快捷栏顺序**：整理页快捷栏按「项目目标相册 → 收藏目标 → 本次会话添加」顺序去重展示，隐藏项始终排除。

#### 返回栈与导航修复

- 从新建任务流程进入整理页时弹出中间的会话创建页，返回键与顶部返回按钮直接从整理页回到主任务列表，不再退回文件夹选择或任务创建流程。
- 重置进度后的返回同样直接落在主列表，并正确触发搜索重置状态。

#### 继承此前未发布的 v1.2.2 修复

- 汇总 `v1.2.2` 修复：纯保留 / 纯视频截帧 / 同目录移动点「应用更改」不再静默无反应；截帧失败绝不误删原视频；应用流程异常时不再卡死（新增 MediaScanner 12 秒超时兜底）；总结面板网格菜单可用、撤销竞态受保护、失败同步提示；合并「保留」与「跳过」后关闭开关可找回跳过按钮；回收站彻底删除失败时保留数据库行可重试。详见下方 [v1.2.2 特性](#v122-应用流水线与同类状态缺陷修复)。

### v1.2.2：应用流水线与同类状态缺陷修复

这一版集中修掉一串「点了应用没反应 / 反应不对」的问题，根子都在应用流水线对「这批操作到底算不算有事要做」的判断，以及失败路径的状态清理。**零 Room schema 迁移，数据库仍保持 `version = 3`，老版本直接覆盖安装不丢任何任务与回收站数据。**

#### 纯「保留」点应用静默无反应

- `ApplyPipelinePolicy.Input` 新增 `noOpMoveCount`、`keepCount`、`conversionCount` 三个计数；`hasMoves` 把同目录移动算进来，并新增 `hasConversions` / `hasKeeps`。只有**真正空批**才返回 `NOTHING_TO_DO`，纯保留（批量或单条「立即执行」）都会进入 `EXECUTE` → 结算、清空待处理队列、关闭总结面板、刷新完成页与进度。
- `needsMoveWriteRequest` 仍然**严格只看 `atomicMoveCount > 0`**：同目录移动不触发多余的 `createWriteRequest` 授权弹窗。
- 纯「视频截帧」批次同样靠 `conversionCount` 进入 `EXECUTE`，正常结算并刷新截帧按钮状态。

#### 截帧失败不再误删原视频（数据丢失修复）

- 旧代码从 `moveFailures` 反推 `failedConversionPaths`，导致「转为图片并删除」在截帧失败时仍把原视频加进待删除列表。现在 `ApplyBatchPlanner` 直接按「转换成功的路径才算删除项」推导：`ScreenshotAndDelete` 只有真正产出了图片才会删除原视频；截帧失败时**原视频绝不进入任何删除 / 回收站 / 授权请求**，条目留在队列里等待重试或改判。
- 转换成功与失败的路径在截帧完成后即精确记录，随批处理上下文一路传到结算，不再经过移动结果猜。

#### 同目录移动（noOp）不再静默

- 同目录移动计入 `hasMoves` 并进入 `EXECUTE`，由 `MediaMoveRepository.executeMoves()` 返回成功结果后正常结算、更新队列并提示；同时不会误导文件夹计数器（它既没离开也没到达任何相册）。

#### 「应用更改」不再卡死

- `applyChanges()`、`applySinglePendingChange()` 以及系统弹窗回调续跑全部改走 `ApplyRunPolicy`：异常时记录日志、清理悬空的批处理上下文、强制把 `isApplyingChanges` 复位并给出明确错误提示；协程取消按规范重抛。
- `DirectMediaRepositoryImpl.scanPathsAndWait()` 加上 `12s` 超时兜底（`ScanWaitPolicy`）：系统 MediaScanner 没按预期回调时打警告并安全返回 `false`，不会再把应用流程永久挂起。

#### 总结面板网格菜单、撤销竞态与失败提示

- Grid / Compact 模式下点击卡片会真正弹出行操作菜单（「改为保留 / 改为删除 / 转换后删除」），不再点了没反应；执行期间卡片点击与撤销按钮一并禁用，与列表模式行为一致。
- 执行中 `revertChange()` / `revertLastChange()` 加了防御守卫，不再与结算并发篡改队列。
- 全部失败时除了 `error` 之外**同步写入 `toastMessage`**，总结面板还开着也能立刻看到失败反馈，不会再被弹窗盖住。
- 截帧按钮状态改为从当前待处理队列**实时推导**（改判、从 `SavedStateHandle` 恢复、单条应用结算都会跟上）。

#### 跳过按钮不再永久消失

- 开启「合并“保留”与“跳过”」时不再顺手把独立的「隐藏跳过按钮」偏好写成 `true`；关闭合并时显式把该标志复位为 `false`，老用户升级后关掉开关就能找回跳过按钮。

#### 回收站彻底删除失败保留数据库行

- `TrashRepository.permanentlyDeleteItems()` 与 `emptyTrash()` 均逐项核查物理文件是否真的删除成功（或原本已不存在），**只对成功移除的 ID 调用 `trashDao.deleteByIds`**，彻底移除 `deleteAll()`；删不掉的文件保留在回收站列表里可以再次重试。
- 需要系统授权的已入库删除在 `createTrashRequest` / `createDeleteRequest` 构造失败时，不再静默降级成应用内删除，而是按失败保留并弹 `delete_request_failed_toast`。

#### 保持不变的部分

- **完全离线**：Release Manifest 中 `INTERNET` 权限仍为 **0 处**，没有任何网络请求、遥测或上传。
- **开源与联动**：依旧以 **GPL-3.0** 发布，与 [ACG Image Tracer](https://github.com/AsCrovo/acg-image-tracer) 的跨 App 溯源联动（`<queries><package android:name="com.ascrovo.acgtracer" /></queries>`）完全保留；数据库仍是 `version = 3`。

### v1.2.1：清后台恢复与防假完成（方案 A-1）

这一版集中修掉一个「看起来做完了、其实没做」的信任问题：旧逻辑在滑动时就把 `DELETE` / `MOVE` 写进了 `task_media_states`，与真正执行后写入的值一模一样。于是只要在「已滑动、未确认应用」时清后台或被系统强杀，重新打开任务就会把照片从队列里过滤掉，任务卡片宣称已完成，跳转面板写着「已删除」——可文件其实还躺在相册里。**零 Room schema 迁移，数据库仍保持 `version = 3`，老版本直接覆盖安装不丢任何任务与回收站数据。**

#### 清后台 / 强杀进程后自动恢复未确认队列

- `MediaDecision` 新增 **`PENDING_DELETE` / `PENDING_MOVE`** 两种「已排队、未执行」状态：滑动只写入待执行值，只有真正落盘成功才写成最终的 `DELETE` / `MOVE`；「保留」不产生磁盘副作用，仍立即记为最终态。
- 重新打开任务时 `PendingRecoveryPolicy` 会按 `updatedAt` 顺序重建整批待确认操作，与 `SavedStateHandle` 去重；照片外部已消失的孤儿行自动清理，不留下指向不存在文件的幽灵任务。
- 结算批次时 `SettlementPersistencePolicy` 会先清掉移动前的旧路径行、再在新路径写入最终 `MOVE`，路径变化后不会残留 `PENDING_MOVE` 幽灵记录。

#### 整理页顶部非模态恢复横幅

- 检测到恢复出的未确认操作时，整理页顶部弹出**非模态横幅**（中文 / English 双语），明确告知「已恢复 N 项未确认操作（含 M 项删除、K 项移入）」。
- 横幅提供两个动作：**「查看并应用」**直接回到那批待确认操作，**「放弃」**清空这些待执行记录并把任务退回进行中，绝不擅自替用户执行删除。

#### 外部删除或目标文件夹失效时精准退回

- 照片在整理过程中被外部 App 删除 / 移动：恢复时自动清理对应的待执行记录，不再对不存在的文件反复尝试执行。
- 移动目标相册被删除或卸载失效：对应的待移入记录会被清空、照片**退回待整理队列**，**不再偷偷重建已被删掉的目录**。

#### 任务卡片拆分「已处理」与「待确认」，杜绝假完成

- `TaskCompletionPolicy` 不再把只是排队、尚未执行的滑动计入「已处理」，并且只有当队列刷完且没有任何待确认操作时才写入 `COMPLETED`；从总结面板、恢复横幅或退出对话框放弃批次时，清理记录并把任务降回 `ACTIVE`。
- 任务卡片新增独立**「待确认 N 项」**徽标，与「已处理」徽标并存且清晰区分，带待确认操作的任务**永远不会被归入已完成分组**。
- 跳转面板的 `QueueItemStatus` 把两种 `PENDING_*` 值映射为「待删除 / 待移入」药丸，未执行的删除绝不会显示成「已删除」。

#### 收窄清库兜底与清理遗留 schema

- `DatabaseModule` 原先无条件启用 `fallbackToDestructiveMigration`，Release 构建一旦遇到 schema 意外就会静默丢掉任务列表与回收站。现在该兜底**仅在 Debug 构建生效**，Release 只保留全部显式迁移（1 → 3），出问题宁可显式报错也不清库。
- 删除误留的 `app/schemas/.../5.json`（数据库实际仍是 `version = 3`），schema 目录回归 1 / 2 / 3 三份真实历史。
- 新增 6 组纯 JVM 单元测试覆盖上述策略，**543 / 543 全部通过，0 失败**。

#### 保持不变的部分

- **完全离线**：Release Manifest 中 `INTERNET` 权限仍为 **0 处**，没有任何网络请求、遥测或上传。
- **开源与联动**：依旧以 **GPL-3.0** 发布，基于上游 [loopotto/CleanSweep](https://github.com/loopotto/CleanSweep) 二次开发并保留原始归属声明；与 [ACG Image Tracer](https://github.com/AsCrovo/acg-image-tracer) 的跨 App 溯源联动（`<queries><package android:name="com.ascrovo.acgtracer" /></queries>`）完全保留。

### v1.2.0：云同步防护 & 媒体库原子操作

这一版集中解决一个非常具体的痛点：**删掉的照片过一会儿又自己回来了**。根因不在删除逻辑本身，而在于「文件层删除」对云同步相册是不可见的——小米云 / HyperOS 相册、Google 相册相机备份会把 `renameTo` 或裸 `File.delete()` 解读为「本地数据丢失」，然后贴心地帮你从云端下载回来。

#### 移动 / 删除全面走 MediaStore 批量授权（原子语义）

- **移动**：新增 `MediaStore` 原子移动通道，连同系统媒体条目一起搬走，云端只保留一份。Android 11+ 每批移动弹出一次系统确认框，一次授权覆盖整批。
- **删除**：`系统回收站` 与 `直接永久删除` 都改为 `MediaStore.createTrashRequest` / `createDeleteRequest` 批量授权，在具体集合 URI（`content://media/external/images/media/<id>`、`video/media/<id>`）上执行。系统真正删除行与字节，云同步引擎看到的是正常删除，不会回补。
- **混合批次拆分**：一个批次里既有已被媒体库索引的文件、也有索引不到的散落文件时，自动拆成「走系统授权」与「文件层校验删除」两半，**一个未索引文件再也不会让整批失败**。
- **授权后只校验不重删**：拿到授权后仅用 `!File(path).exists()` 复核结果，绝不再删一遍、也不再重扫一遍。
- **取消即零副作用**：任意一个系统弹窗被取消，都不会静默降级成 `File.delete`，也不会偷偷改走应用内回收站；混合「移动 + 删除」批次取消第二次弹窗时，已完成的移动照常落定，删除项保持待处理。

#### 默认兼容云同步 + 设置页可切「极速静默」

- Android 11+ 新装默认「系统回收站（兼容云同步）」，Android 10 因无系统回收站 API 退回应用内回收站；用户手动选过的模式永不被默认值覆盖。
- 设置页「删除方式 / 移动方式」每项都带明确副标题：标注哪些**兼容云同步**、哪个是**极速静默但可能触发云回补**，并给出不可用时的自动回退提示。
- 想要绝对零弹窗的老手感？把「移动方式」切到**极速静默**、删除方式切到**应用内回收站**即可，代价是云同步相册可能回补一份副本——这个取舍现在由你明示选择，而不是被动踩坑。

#### `.trashed-*` 防误扫过滤与负哈希命名放行

- 系统回收站不会把文件搬进隐藏目录，而是**原地改名**成 `.trashed-<时间戳>-IMG_0001.jpg`。旧逻辑只按扩展名判断媒体，于是刚删掉的照片会立刻作为「新照片」回到队列——用户看到的就是「删了又回来」。
- 新增 `MediaScanFilter` 统一过滤 `.trashed-`、`.pending-`（尚未发布的行）、`._`（AppleDouble 双胞胎文件）、`.nomedia` 等系统级标记，覆盖文件系统扫描、MediaStore 快照与索引状态查询三条路径。
- **关键取舍：只按「点」开头判定系统标记，不再猜 `-` / `~` 前缀。** 中文安卓环境里 `-123456789.jpg`、`-7b3a2e1f.png` 这类负哈希文件名（QQ、微信、各类图站下载器）以及 `~01.png` 都是**真实照片**，早期的「前缀黑名单」会把它们静默吞掉。现在这类文件一律正常显示。

#### 大相册性能与回收站 / 跳转交互

- **万张级相册秒开**：预提取排序键消除十几万次 JNI `stat()`、改用 `inJustDecodeBounds` 读图尺寸、取消主线程逐批重排、单相册 LRU 内存缓存、跳转面板搜索与日期分组异步化。
- **回收站交互升级**：单击查看大图预览（原图、文件名、原相册与原路径、大小、剩余天数，可单张还原 / 彻底删除），长按进入多选；返回键优先关预览、再退多选。
- **日期跳转升级**：超长横向日期条改为 **年 → 月 → 日分级选择器**，顶部可实时切换 8 种排序，每张照片标识当前处理结果（待保留 / 已保留 / 待删除 / 待移入 / 已跳过）。
- **可拖拽底栏**：删除、保留、撤销、跳过、待处理、分享、打开方式、移至待编辑、视频截帧全部常驻，**长按拖动可自由调整顺序与跨行排布**，静默自动保存，顶栏菜单与设置页均可一键恢复默认。
- **待处理列表支持单张操作**：立即执行、改判保留 / 删除、撤销、跳转定位。

#### 与 ACG Image Tracer 跨 App 溯源联动（方案 C）

- 整理页底栏与长按菜单新增**「图片溯源」**，把当前静态图片连同**原始文件名**通过标准 `ACTION_SEND` 交给 `com.ascrovo.acgtracer`，并以读权限授予其访问该 `content://` URI。
- Manifest 增加 `<queries><package android:name="com.ascrovo.acgtracer" /></queries>`，让 Android 11+ 能正确探测到该应用；未安装时给出明确中文提示而不是 `ActivityNotFoundException`。
- 视频不支持溯源，按钮自动隐藏并提示；原有「分享」「用其他应用打开」行为完全不变，没装 tracer 也不影响任何既有功能。

### v1.1.0：Material 3 视觉重构与真机问题修复

- **全页面 Material 3 视觉美化**：浅色 / 深色 / AMOLED Surface 层级、圆润卡片体系、首页分段胶囊切换器、带百分比的圆角进度条、空态光晕图标、弹性胶囊引导指示器。
- **底部常驻操作栏 & 长按自定义布局**：常驻按钮 + 长按拖动调整顺序与跨行排布（本版首次引入，`v1.2.0` 继续打磨）。
- **回收站交互升级**：单击预览、长按多选（本版首次引入）。
- **跳转与搜索面板增强**：8 种排序实时切换、处理结果标识、日期选择器、移除整理页冗余搜索图标。
- **待处理列表支持单张操作**。
- **设置项完善**：新增「合并“保留”与“跳过”」开关、媒体索引状态缓存（不再每次打开重复全盘扫描）、目标相册栏布局说明、更新「关于」页面为 PhotoSweep 项目信息。
- **性能修复**：大相册秒开优化、修复 Android 11+ FUSE 下应用内回收站为空、修复 `DATE_TAKEN` 毫秒被重复乘 1000 导致的异常年份、修复同图同时进入保留与删除导致崩溃、修复任务重置进度后仍跳过旧图、修复快捷栏手动移除文件夹重进复现、修复「使用其他应用打开」打开错误图片。

---

## 安装与权限

### 环境要求

- Android 10（API 29）或更高
- 推荐 Android 11+，以使用「所有文件访问权限」带来的零弹窗整理体验，以及 `MediaStore` 批量授权（云同步安全）

### 下载安装

前往 [Releases](https://github.com/AsCrovo/PhotoSweep/releases) 页面下载最新的 `photosweep-vX.Y.Z-release.apk`，直接在设备上安装即可。

当前版本请下载 **[`photosweep-v1.3.0-release.apk`](https://github.com/AsCrovo/PhotoSweep/releases/download/v1.3.0/photosweep-v1.3.0-release.apk)**，同页附 `SHA256SUMS.txt` 可用于校验完整性：

```powershell
# Windows PowerShell
Get-FileHash .\photosweep-v1.3.0-release.apk -Algorithm SHA256
```

```bash
# macOS / Linux
sha256sum -c SHA256SUMS.txt
```

Release APK 沿用与历史版本**完全相同的签名证书**，可直接覆盖安装，已有整理任务、进度、回收站数据与设置都会保留，无需卸载（`v1.3.0` 数据库升级为 `version = 4`，内置 `MIGRATION_3_4` 显式迁移，支持从 `v1.2.1` 及更早版本直接覆盖安装并保留旧任务、媒体状态、进度与回收站数据）。

### 必须授予「所有文件访问权限」

这是本应用**唯一必需**的核心权限：

> 设置 → 应用 → PhotoSweep → 权限 → 所有文件访问权限 → 允许

**为什么需要它？** Android 的 MediaStore 接口无法可靠地完成跨目录的移动、重命名和删除；如果只申请媒体读取权限，每次整理都要被系统授权弹窗打断一次，几千张照片就是几千次弹窗。授予所有文件访问权限后，整理过程完全无弹窗，移动和删除都是一步到位。

如果不授予该权限，应用会在引导页明确提示并停留在该步骤，不会带着残缺的功能继续运行。

### 权限与隐私声明

| 项目 | 状态 |
|:--|:--|
| `INTERNET` 权限 | **不存在**（Release Manifest 已核验 0 处） |
| 网络请求 / 遥测 / 统计 SDK | 无 |
| 照片上传 | 从不发生 |
| 跨 App 数据传递 | 仅在你点击「图片溯源」时，把**当前这一张**照片经本地 Intent 交给 ACG Image Tracer，并只授予该次读权限 |

---

## 从源码构建

### 依赖

- JDK 17（构建脚本固定使用 `jvmToolchain(17)`）
- Android SDK，`compileSdk = 36`
- 首次构建需联网下载 Gradle 与依赖

### 配置 SDK 路径

在项目根目录创建 `local.properties`（该文件**不会被提交**）：

```properties
sdk.dir=D\:\\path\\to\\your\\android-sdk
```

### 构建 Debug 包

```bash
./gradlew.bat assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

### 运行单元测试

```bash
./gradlew.bat testDebugUnitTest
```

测试全部是纯 JVM 单元测试（排序、删除批次规划、扫描过滤、Intent 契约等），无需真机或模拟器。

### 配置 Release 签名

Release 签名信息**全部来自本地未跟踪文件**，仓库内不存在任何密钥。请在 `local.properties` 中追加以下四项（与 `sdk.dir` 并列，不要覆盖它）：

```properties
PHOTOSWEEP_RELEASE_STORE_FILE=photosweep-release.jks
PHOTOSWEEP_RELEASE_STORE_PASSWORD=你的密钥库密码
PHOTOSWEEP_RELEASE_KEY_ALIAS=photosweep
PHOTOSWEEP_RELEASE_KEY_PASSWORD=你的密钥密码
```

其中 `PHOTOSWEEP_RELEASE_STORE_FILE` 为相对于项目根目录的 keystore 路径。四个字段也可以改用 Gradle 属性（`-PPHOTOSWEEP_RELEASE_...`）或同名环境变量提供。

生成一份自签名密钥库：

```bash
keytool -genkeypair -v \
  -keystore photosweep-release.jks \
  -alias photosweep \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=PhotoSweep, OU=Personal, O=AsCrovo, L=Beijing, S=Beijing, C=CN"
```

> **四个字段只要缺任意一个，`release` 签名配置就不会被创建**，构建会产出一个未签名的 Release APK，而 Debug 构建完全不受影响。这是刻意设计：CI 或没有密钥的同学也能正常编译。

### 构建 Release 包

```bash
./gradlew.bat assembleRelease
```

产物：`app/build/outputs/apk/release/photosweep-v1.3.0-release.apk`

Release 构建默认开启 **R8 代码混淆 + 资源压缩**（`isMinifyEnabled = true`、`isShrinkResources = true`）。

### 提交前请确认

```bash
git ls-files | findstr /i "jks keystore"     # 应为空
```

`local.properties`、`*.jks`、`*.keystore`、`keystore.properties` 均已在 `.gitignore` 中排除。

---

## 技术栈

- **语言**：Kotlin
- **UI**：Jetpack Compose + Material 3
- **依赖注入**：Hilt（含 `HiltWorkerFactory` 接入 WorkManager）
- **数据库**：Room
- **图片加载**：Coil（含视频帧解码）
- **媒体播放**：Media3 / ExoPlayer
- **偏好存储**：DataStore Preferences
- **后台任务**：WorkManager
- **系统媒体操作**：MediaStore（`createTrashRequest` / `createDeleteRequest` / 原子移动）

### 关于 R8 混淆

Release 包经过完整混淆与压缩（APK 体积约 11.5 MB，Debug 包约 79.6 MB）。混淆规则中特别保留了 WorkManager 反射实例化所需的构造器与 Hilt 生成的工厂类，否则会出现 `NoSuchMethodException` 导致后台索引任务静默失败。

---

## 相关项目

- **[ACG Image Tracer](https://github.com/AsCrovo/acg-image-tracer)** —— 姊妹项目，图片 Booru 出处溯源（Android + Windows）。与 PhotoSweep 通过标准 Intent 联动，可对正在整理的照片一键溯源。

---

## 开源协议与上游归属

本项目基于 **[loopotto/CleanSweep](https://github.com/loopotto/CleanSweep)** 二次开发，上游项目同样以 **GNU General Public License v3.0** 授权。

PhotoSweep 在原项目基础上做了以下方向的重构：

- 移除了重复照片扫描相关功能
- 将「一次刷完」的单次会话改为**可持久化的多任务待办清单**
- 新增 8 种排序、队列搜索与进度直跳、外部增删动态同步与 `新` 角标、双模式回收站
- 新增 Material 3 全页面视觉体系与可拖拽底栏（`v1.1.0`）
- 新增 `MediaStore` 原子移动与批量授权删除，解决云同步相册回补重复副本问题（`v1.2.0`）
- 新增系统级标记（`.trashed-*` / `.pending-*` / `._*`）扫描过滤，避免已删照片回流（`v1.2.0`）
- 新增与 ACG Image Tracer 的跨 App 溯源联动（`v1.2.0`）
- 新增待删除 / 待移入的「待确认」持久化，清后台或强杀进程后自动恢复未确认队列，并拆分任务卡片的「已处理 / 待确认」徽标杜绝假完成（`v1.2.1`）
- 新增整理页非模态恢复横幅、目标文件夹失效时退回待整理、Release 收窄 `fallbackToDestructiveMigration` 清库兜底（`v1.2.1`）
- 修复纯保留 / 纯视频截帧 / 同目录移动点应用静默无反应，截帧失败误删原视频，应用锁卡死，网格菜单缺失，合并保留跳过重启丢失，回收站删失败仍清行（`v1.2.2`）
- 全新重设计 PhotoSweep 旗舰应用图标（Adaptive + Monochrome + 全密度 PNG）并完成全页面 Material 3 视觉精修（`v1.3.0`）
- 新增项目级目标相册管理（Room schema v4，`MIGRATION_3_4` 自动迁移）、整理页搜索状态多选与日期区间筛选、返回栈直达主任务列表修复（`v1.3.0`）
- 完成全量简体中文本地化

依据 GPL-3.0 的要求，本项目同样以 **GPL-3.0** 发布，完整许可证文本见 [LICENSE](LICENSE)。原始版权声明（Copyright © 2025 LoopOtto）已在源文件头部保留。任何基于本项目的衍生作品也必须以 GPL-3.0 开源。

---

## 许可证

```
Copyright (C) 2025 LoopOtto
Copyright (C) 2026 AsCrovo (modifications)

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.
```

完整文本参见 [LICENSE](LICENSE)。
