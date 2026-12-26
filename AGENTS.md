# AGENTS.md · PhotoSweep 架构速查卡

> 面向 AI / 开发者的开局速查。详细用户向说明见 `README.md`（37 KB，按版本记录特性）；
> 本文件只列「改代码前必须知道的事实」。当前版本：`versionCode 15 / versionName 1.5.0`。

## 1. 项目定位与技术栈

- **定位**：本地相册「待办清单式」整理工具。用户为若干相册建任务，在滑动整理页逐张 **右滑保留 / 左滑删除 / 底部快捷栏移入目标相册**，最后点「应用更改」经 MediaStore 批量授权落盘；支持外部增删同步、只读回看、应用内/系统双模式回收站。
- **GPL-3.0**，基于 `loopotto/CleanSweep` 二次开发；分包名 `com.photosweep`，`namespace = com.cleansweep`，`rootProject.name = cleansweep`，源码全在 `app/src/main/java/com/cleansweep/`。
- **完全离线硬红线**：Manifest 无 `INTERNET`（Release APK 已用 aapt2 核验 0 处）；唯一对外动作是「图片溯源」把当前单张照片经 `ACTION_SEND` + 读授权 URI 交给 `com.ascrovo.acgtracer`（`<queries>` 仅声明该包）。合并清单里 media3/work-runtime 会带进 `ACCESS_NETWORK_STATE`、`RECEIVE_BOOT_COMPLETED`，属正常，但 `INTERNET` 必须始终为 0。
- **平台**：minSdk 29（Android 10），target/compileSdk 36，JDK 17（`jvmToolchain(17)`）；Gradle 8.14.3，AGP 8.11.2，Kotlin 2.2.20，KSP 2.2.20-2.0.2。
- **栈**：Jetpack Compose（BOM 2026.01.01，Material 3 1.4.0）+ Navigation Compose 2.9.7 + Hilt 2.57.1（含 `HiltWorkerFactory`）+ Room 2.8.4（KSP，schema 导出）+ DataStore Preferences + WorkManager 2.11.1 + Coil 2.7.0（coil-compose/video/gif）+ Media3/ExoPlayer 1.9.2 + Accompanist Permissions + AboutLibraries。
- **架构**：MVVM + UDF，`domain/` 下 54 个 Kotlin 文件（含 20 个无 Android 依赖的 `*Policy` 规则对象，全部纯 JVM 单测）；`SingleActivity` → `MainApp` → `AppNavigation` → 各 Screen/ViewModel。Hilt 模块在 `di/`（`AppModule`、`DatabaseModule`、`RepositoryModule`）。
- **规模**：主代码 132 个 `.kt` / 约 3.7 万行；测试 49 个类 / 770 个 `@Test`（全 JVM，无 Robolectric/真机依赖）。

## 2. 核心目录与关键文件映射

路径前缀统一为 `app/src/main/java/com/cleansweep/`。

### 2.1 入口、导航与全局

| 文件 | 职责 |
|---|---|
| `CleanSweepApp.kt` | `@HiltAndroidApp`；Coil `ImageLoaderFactory`（VideoFrameDecoder、25% 内存、512 MB 磁盘缓存）；WorkManager `Configuration.Provider` 注入 `HiltWorkerFactory`；冷启动后台 `trashRepository.purgeExpiredAndOrphans()` |
| `ui/MainActivity.kt` | 唯一 Activity；SplashScreen 等待偏好加载；主题 / 动态色 / 强调色 / 语言（`AppCompatDelegate.setApplicationLocales`）；启动时 `proactiveIndexer.scheduleGlobalIndex()` |
| `ui/MainViewModel.kt` | 暴露 theme/locale/accent/onboarding 状态；`onAppResumed()` 检测外部文件变化后投递 `AppLifecycleEventBus` |
| `ui/MainApp.kt` | 检查 onboarding 与 `MANAGE_EXTERNAL_STORAGE`；已授权直达 `Screen.TaskList`，未授权显示 `PermissionRequiredScreen` |
| `ui/navigation/AppNavigation.kt` | 路由：`onboarding`、`session_setup?forceRefresh={bool}`、`tasks`、`swiper/{taskId}`、`settings`、`trash`、`move_history`、`libraries`。**返回栈约束**：`returnToTaskList` 兜底；新建任务进入 Swiper 时 `popUpTo(TaskList.route)` 弹出创建页；`onNavigateUpAndReset` 通过 `RESET_SEARCH_RESULT_KEY` 通知任务列表重置搜索；所有返回路径都落在 `tasks` |
| `ui/BaseActivity.kt`、`ui/theme/` | `BaseActivity` 在 `onResume` 触发 `mainViewModel.onAppResumed()` 检测外部变化；`AppTheme` 5 档（`SYSTEM`/`LIGHT`/`DARK`/`DARKER`/`AMOLED`）+ 动态取色 + 预设强调色（`AccentColors`、`Typography`、`SemanticColors`） |
| `util/ProactiveIndexer.kt` + `work/ProactiveIndexingWorker.kt` | `@HiltWorker` 唯一后台任务 `GlobalMediaIndex`（`ExistingWorkPolicy.KEEP`、要求存储不低），扫描未索引媒体并预热缩略图 |

### 2.2 数据层（Room / 仓库 / 媒体）

| 文件 | 职责 |
|---|---|
| `data/db/CleanSweepDatabase.kt` | Room DB `photosweep_db`，`version = 5`，`exportSchema = true`；6 张表：`folder_details_cache`、`organization_tasks`、`task_media_states`、`task_target_albums`、`trash_items`、`move_history`；schema JSON 在 `app/schemas/com.cleansweep.data.db.CleanSweepDatabase/1..5.json` |
| `data/db/Migrations.kt` | 显式迁移 `MIGRATION_1_2`（任务表）、`MIGRATION_2_3`（回收站表）、`MIGRATION_3_4`（`task_target_albums` + `organization_tasks.targetAlbumsInitialized`）、`MIGRATION_4_5`（`move_history` 表及索引），汇总为 `ALL_MIGRATIONS`；无 autoMigration |
| `di/DatabaseModule.kt` | `Room.databaseBuilder(...).addMigrations(*ALL_MIGRATIONS)`；**仅 `BuildConfig.DEBUG` 才追加 `fallbackToDestructiveMigration(dropAllTables = true)`**，Release 绝不删库，schema 不符直接抛异常 |
| `data/db/entity/TaskMediaStateEntity.kt` | `MediaDecision` 词汇表：`KEEP`/`DELETE`/`MOVE`/`SKIP`/`PENDING`/`PENDING_DELETE`/`PENDING_MOVE`（按字符串持久化，名字不可改；`FINAL_DECISIONS` 只含前三个） |
| `data/db/entity/OrganizationTaskEntity.kt` | `TaskStatus`（`ACTIVE`/`COMPLETED`/`ARCHIVED`）；`bucketPathsJson` = 该任务的「整理相册（源相册）」，`anchorMediaPath` 断点续整，`targetAlbumsInitialized` 目标相册一次性初始化标志 |
| `data/db/entity/TaskTargetAlbumEntity.kt`、`TrashItemEntity.kt`、`MoveHistoryEntity.kt`、`FolderDetailsCache.kt` | 项目级移动目标相册（主键 `taskId+path`，级联删除）；回收站行（30 天保留）；移动历史行（按 `batchId` 分组、保留最近 5000 条、`revertedAt` 标记撤回）；相册列表缓存 |
| `data/db/dao/*.kt` | `OrganizationTaskDao`（任务 + 状态 upsert/批量删，`updateBucketPathsAndClearStates` 同事务）、`TaskTargetAlbumDao`（`removeTargetAndPendingMoves`、`renameTargetAndPendingMoves` 同事务）、`TrashDao`、`MoveHistoryDao`（`insertAndPrune` 同事务）、`FolderDetailsDao` |
| `data/repository/MoveHistoryRepository.kt` + `domain/history/MoveHistoryPolicy.kt` | 移动历史仓库与纯 JVM 规则：仅落地校验通过（`VERIFIED`、非 no-op）才写入；按文件名/原相册/目标相册/任务名搜索；按日期与批次倒序分组；撤回候选拆分与 `revertedAt` 标记；默认上限 5000 条 |
| `domain/repository/TaskRepository.kt` + `data/repository/TaskRepositoryImpl.kt` | 任务 CRUD、整理相册增删（`addSourceAlbum`/`removeSourceAlbum` 只清理任务自己的 decision 行，**不删设备照片**）、目标相册增删改（`removeTargetAlbum` 同时丢弃指向它的 `PENDING_MOVE`）、状态保存（`saveState(s)`/`clearStates` 按 900 分块）/ 恢复判断（`countStatesWithDecisions`）；`TaskBucketPathsCodec` 编解码路径列表 |
| `domain/repository/MediaRepository.kt` + `data/repository/DirectMediaRepositoryImpl.kt` | 媒体扫描/排序/缓存/索引状态/相册列表；`scanPathsAndWait` 走 `ScanWaitPolicy` 12 秒超时；`createNewFolder`、`handleFolderRename/Move` 等文件系统工具 |
| `data/repository/PreferencesRepository.kt` | DataStore `"settings"`；`DeleteMode`（`APP_TRASH`/`SYSTEM_TRASH`/`PERMANENT`）、`MoveMode`（`MEDIA_STORE_ATOMIC`/`DIRECT_FILE`）、主题/语言/敏感度/底栏布局/外部新媒体策略 `AUTO_APPEND`/`PROMPT_MANUAL` 等全部偏好 |
| `data/repository/TrashRepository.kt` | 应用内回收站：`<external>/.PhotoSweepTrash/`（带 `.nomedia`），移入/还原/彻底删除（逐项核验物理文件，删不掉保留行）/ `purgeExpiredAndOrphans`；命名与过期规则在 `domain/trash/TrashPathHelper` 等 |

### 2.3 媒体库原子操作与云同步兼容（v1.2.0 起的核心）

| 文件 | 职责 |
|---|---|
| `data/repository/MediaMoveRepository.kt` | 移动双通道：`prepareMoves` 分流 `atomicMoves`/`degradedMoves`/`noOps`；`createWriteRequest(uris)` 每批一次 `MediaStore.createWriteRequest`；`executeMoves` 原子通道 `ContentResolver.update(RELATIVE_PATH, DISPLAY_NAME)` 保留 `_ID`，降级通道走 `HardenedFileMover`；`tryUpdateStaleRow` 补修陈旧行 |
| `domain/media/MediaStoreMovePlanner.kt` | 纯函数判定可原子移动还是降级（`NOT_INDEXED`/`CROSS_VOLUME`/`NOT_ALLOWED_DIRECTORY`/`INVALID_PATH`），降级仍必须完成移动 |
| `domain/mover/HardenedFileMover.kt` | 文件级移动三防：`UniqueFileNamePolicy` 防覆盖（`IMG_001 (1).jpg`）、跨卷流式复制并保留 `lastModified` 且校验大小、失败回滚残片；`FileOperations` 可注入以便 JVM 测试 |
| `data/repository/MediaDeleteRepository.kt` | 删除分批：`prepareDelete` 按 `DeleteRequestPolicy` 分成需系统授权的已索引 half 与文件级 half；`createTrashRequest`/`createDeleteRequest` 只接收具体集合 URI；授权后仅 `!File.exists()` 核验，**绝不再 `ContentResolver.delete` 一遍**；取消即零副作用 |
| `domain/mover/DeleteRequestPolicy.kt`、`DeleteModeCodec.kt`、`MoveModeCodec.kt` | 批量计划与 API 感知默认值：`SYSTEM_TRASH`（API 30+ 默认，云同步安全）/ API 29 默认 `APP_TRASH`；移动默认 `MEDIA_STORE_ATOMIC`；用户选过的模式永不被默认覆盖 |
| `data/media/MediaStoreRowResolver.kt` | 唯一「路径 → 具体媒体 URI」解析点：`content://media/external/{images|video}/media/<id>`；**不得把 `content://media/external/file/<id>` 传给任何 create*Request**（平台报 "All requested items must be Media items"） |
| `domain/mover/ApplyPipelinePolicy.kt`、`ApplyBatchPlanner.kt`、`ApplyRunPolicy.kt`、`BatchSettlementPolicy.kt`、`SettlementPersistencePolicy.kt`、`SettlementFeedbackPolicy.kt` | 应用流水线：`REQUEST_MOVE_WRITE → REQUEST_DELETE → EXECUTE`（移动必须先于删除）；取消绝不降级；`needsMoveWriteRequest` 仅看 `atomicMoveCount > 0`（同目录 no-op 不弹授权框）；纯保留/纯截帧/同目录移动都进入 `EXECUTE` 正常结算；`ScreenshotAndDelete` 只有截帧成功才删原视频；移动结算必须清旧路径 `PENDING_MOVE` 并在**新路径**写 `MOVE`（防幽灵行）；`ApplyRunPolicy` 异常复位 `isApplyingChanges` 并提示 |
| `domain/media/MediaScanFilter.kt`、`UniqueFileNamePolicy.kt`、`MediaStorePathHelper.kt`、`MediaTimestampNormalizer.kt`、`MediaShareUriResolver.kt`、`ScanWaitPolicy.kt` | 扫描过滤：只拒绝 **点开头** 系统标记（`.trashed-`、`.pending-`、`._`、`.nomedia`），**不得按 `-`/`~` 前缀过滤真实照片**；时间戳归一化（`DATE_TAKEN` 毫秒防重复乘 1000）；分享 URI 解析；扫描等待超时 12 s |

### 2.4 整理流水线状态与同步（`domain/`、`data/media/`）

| 文件 | 职责 |
|---|---|
| `domain/swiper/SwipePersistencePolicy.kt` | 滑动即落库的决策映射：删除/移入写 `PENDING_DELETE`/`PENDING_MOVE`，**只有结算后才写终值** `DELETE`/`MOVE`；保留立即 `KEEP`；截帧持久化为 `SKIP`；截帧+删除为 `PENDING_DELETE`/`DELETE` |
| `domain/swiper/PendingRecoveryPolicy.kt` | 重启/清后台恢复未应用批次：只认 `PENDING_*`；原图不在 → 报告孤儿清行；目标目录不存在 → 退回普通队列不重建目录；已有内存项按路径去重；按 `updatedAt` 升序保证撤销顺序 |
| `domain/swiper/PendingChangePolicy.kt`、`PendingConversionPolicy.kt`、`SkipMergePolicy.kt`、`ActionBarLayout.kt`、`ExternalRemovalFilter.kt`、`ProgressSourcePolicy.kt` | 同一张照片在待处理列表最多一条；截帧状态推导；合并保留/跳过开关；可拖拽底栏（`SwiperBarAction`）布局；外部消失项过滤；进度/首个未处理项来源 |
| `domain/task/TaskCompletionPolicy.kt`、`TaskProgressReconciler.kt`、`CompletedTaskReviewPolicy.kt`、`TaskSourceAlbumPolicy.kt`、`TaskTargetAlbumPolicy.kt` | 「已处理」只计终值决定；有 pending 或未执行 `PENDING_*` 不得 `COMPLETED`；回看模式 `KEPT`/`PROCESSED`/`ALL`/`SKIPPED` 纯只读不动进度；整理相册增删校验（至少保留 1 个、加相册后可复活已完成任务）、目标相册校验 |
| `domain/sync/TaskQueueSyncEngine.kt` + `data/media/MediaStoreChangeObserver.kt` | 外部增删同步：ContentObserver 监听 images+video 去抖合并；`AUTO_APPEND` 或 `PROMPT_MANUAL`（横幅待用户接受）；返回 `QueueSyncResult`（移除/追加/待确认、新锚点、计数） |
| `domain/search/*.kt` | `QueueSearchHelper`、`QueueStatusFilter`（多选 OR）、`QueueDateRange`/`QueueDatePreset`（AND 组合）、`QueueDateGrouping`、`QueueItemStatus`、`QueueFilteredViewPolicy`（「仅查看筛选结果」子集与防假完成规则）：文本+日期+状态+仅外部新增的筛选、跳转与仅查看模式 |
| `domain/trace/*.kt` | 与 ACG Image Tracer 的 Intent 契约（`TARGET_PACKAGE = com.ascrovo.acgtracer`、`EXTRA_ORIGINAL_FILENAME`、`EXTRA_SOURCE_APP = com.photosweep`），纯字符串逻辑 + 工厂/目标探测 |
| `domain/bus/*.kt` | `AppLifecycleEventBus`、`FileModificationEventBus`、`FolderUpdateEventBus` 进程内事件总线 |

### 2.5 整理页（Swiper）与回看

| 文件 | 职责 |
|---|---|
| `ui/screens/swiper/SwiperScreen.kt`（约 3400 行） | 整理主界面：牌堆滑动、缩放/长按、视频静音/倍速、底栏快捷栏与拖拽、非模态恢复横幅、完成面板、`CompletedReviewViewer`（约 2939 行处，纯只读照片浏览） |
| `ui/screens/swiper/SwiperViewModel.kt`（约 5000 行） | 核心状态机：`initializeTask`、`keepCurrentItem`/`deleteCurrentItem`/`moveToFolder`/`captureCurrentVideoFrame`/`handleSkip`、`applyChanges`/`applySinglePendingChange`、`onMoveWriteConfirmed`/`onMoveWriteCancelled`、`onDeleteRequestConfirmed`/`onDeleteRequestCancelled`、`settleBatch`、`persistTaskProgress`；回看 `startCompletedReview`/`exitCompletedReview`/`stepCompletedReview`；搜索跳转 `showQueueJump`/`jumpToIndex`/`toggleQueueJumpStatusFilter`/`setQueueJumpDateRange` |
| `QueueJumpSheet.kt`、`SummarySheet.kt`、`DateBucketPickerDialog.kt`、`AddTargetFolderDialog.kt` | 搜索/进度/日期/状态筛选面板；待处理结算面板（列表/网格/紧凑三视图、单条立即执行/改判）；日期选择器；添加目标文件夹对话框 |

### 2.6 任务列表、相册管理、设置与其他页面

| 文件 | 职责 |
|---|---|
| `ui/screens/task/TaskListScreen.kt` + `TaskListViewModel.kt` + `CreateTaskDialog.kt` | 应用首页（主入口）：进行中/已完成分组（`TaskListTab`），`TaskCardUi` 含已处理/待确认徽标；任务重命名/排序/重置/归档/删除；菜单入口「管理整理相册」「管理目标相册」「查看照片」 |
| `ui/components/SourceAlbumManager.kt` + `ManageSourceAlbumsDialog.kt` | 「整理相册」管理（任务扫描范围）：`FolderSearchManager` 选路径、`TaskSourceAlbumPolicy` 校验、移除前列出待确认操作并确认；`ScopeChange` 回调触发重扫重算 |
| `ui/components/TargetAlbumManager.kt` + `ManageTargetAlbumsDialog.kt` | 「移动目标相册」管理（底部快捷栏目的地）：增删改只动项目配置与 `PENDING_MOVE`，绝不删文件夹 |
| `ui/screens/settings/SettingsScreen.kt`（约 2150 行）+ `SettingsViewModel.kt` | 设置页：带关键词搜索；主题/语言/强调色、删除方式与移动方式（带「兼容云同步 / 可能云回补」副标题）、外部新媒体策略、底栏布局与恢复默认、索引状态、重置历史/收藏、关于与开源许可、回收站入口 |
| `ui/screens/session/SessionSetupScreen.kt` + `SessionSetupViewModel.kt` | 新建任务（选整理相册 + 排序 + 标题），创建后跳 `swiper/{taskId}`，读取 `RESET_SEARCH_RESULT_KEY` 处理重置返回 |
| `ui/screens/trash/TrashScreen.kt` + `TrashViewModel.kt` | 回收站：单击预览、长按多选、还原、彻底删除、剩余天数 |
| `ui/screens/history/MoveHistoryScreen.kt` + `MoveHistoryViewModel.kt` | 移动历史：顶部搜索、按日期与批次倒序分组、视频缩略图播放角标、单条/整批移回原相册（复用 `MediaMoveRepository` + API 30+ 授权弹窗与落地校验）、缺失文件禁用提示、清空记录二次确认（绝不删文件） |
| `ui/screens/onboarding/OnboardingScreen.kt`、`osslicenses/OpenSourceLicensesScreen.kt` | 引导页；AboutLibraries 许可页 |
| `ui/components/*.kt`、`util/*.kt` | `AppDialog`、`FolderSearchManager`（共享文件夹搜索状态）、`FastScrollbar`、`VisualPrimitives`（`AmbientBackdrop` 等）；`PermissionManager`（MANAGE_EXTERNAL_STORAGE）、`FileManager`/`FileOperationsHelper`、`HiddenFileFilter`、`CoilPreloader`、`ThumbnailPrewarmer` |

## 3. 已知硬约束与避坑清单

1. **每次修 bug / 功能改动必须递增 `versionCode` 与 `versionName`**（项目硬约束）：在 `app/build.gradle.kts` 的 `defaultConfig` 中同步提升（当前 `versionCode 15` / `versionName "1.5.0"`；发布节点：`6→1.2.2`、`7→1.3.0`、`8/9→仍 1.3.0`、`10→1.3.0`、`11→1.3.1`、`12→1.3.2`、`13→1.4.0`、`14→1.4.1`、`15→1.5.0`），并在同一提交里同步 README 版本说明。仓库现状提示：29 个提交中仅 12 个改过 `build.gradle.kts`（部分历史 `fix:`/`feat:` 漏 bump，纯文档提交如 `bc71f5d` 则不改版本），不要照抄漏 bump 的历史，代码改动务必自行递增；纯文档提交不强制。
2. **离线红线**：不新增 `INTERNET` 权限、网络库、遥测/上传；合并清单允许出现 media3/work 带入的 `ACCESS_NETWORK_STATE`/`RECEIVE_BOOT_COMPLETED`，但 `INTERNET` 必须为 0，发版前 `aapt2 dump permissions` 复核。
3. **MediaStore 原子语义**：移动优先 `ContentResolver.update(RELATIVE_PATH, DISPLAY_NAME)` 保留 `_ID`；删除/回收站请求必须用 `MediaStoreRowResolver` 给出的具体 `images|video/media/<id>` URI；每批一次授权弹窗；**任何系统弹窗被取消绝不降级为 `File.delete`/`renameTo`**；删除授权后只做存在性核验，不二次 delete。
4. **先移动后删除**：混合批次顺序由 `ApplyPipelinePolicy` 固定；移动授权只在 `atomicMoveCount > 0` 时请求；`ScreenshotAndDelete` 只有截帧成功才允许删除原视频，失败必须留在队列。
5. **待确认状态不落终值**：滑动只写 `PENDING_*`，结算才写 `DELETE`/`MOVE`；移动结算清除旧路径 `PENDING_MOVE` 并在新路径写 `MOVE`；放弃待确认需同时清理内存批次与库中 `PENDING_EXECUTION_DECISIONS`；恢复逻辑见 `PendingRecoveryPolicy`，不要绕过它直接改队列。
6. **不能「假完成」**：已处理计数只算终值决定；`COMPLETED` 要求队列耗尽且无 pending/`PENDING_*`；外部同步/撤销/移除整理相册后要经 `TaskCompletionPolicy`、`TaskProgressReconciler` 重算，必要时把任务从 `COMPLETED` 退回 `ACTIVE`。
7. **扫描过滤只按点前缀**：只过滤 `.trashed-`/`.pending-`/`.nomedia` 类系统标记；**不要把 `-123.jpg`、`~01.png` 当垃圾过滤**（曾造成真实照片消失，已修复）；三条扫描路径（文件系统扫描、MediaStore 快照、索引状态查询）都要走 `MediaScanFilter`。
8. **`fallbackToDestructiveMigration` 仅限 Debug**：`DatabaseModule` 中用 `if (BuildConfig.DEBUG)` 包裹，Release 必须保留显式迁移并「大声失败」；任何 schema 变更都要 `version + 1`、在 `Migrations.kt` 加显式 `MIGRATION_x_y` 并加入 `ALL_MIGRATIONS`、提交新 schema JSON、补迁移测试。旧版本数据（任务/进度/回收站/设置）覆盖安装不得丢失。
9. **Release 签名与覆盖安装**：`local.properties`（未跟踪）四项 `PHOTOSWEEP_RELEASE_STORE_FILE` / `PHOTOSWEEP_RELEASE_STORE_PASSWORD` / `PHOTOSWEEP_RELEASE_KEY_ALIAS` / `PHOTOSWEEP_RELEASE_KEY_PASSWORD` 缺任一则 release 签名配置不创建 → 产出未签名 APK（也可用 `-P` Gradle 属性或同名环境变量提供）；keystore 为 `photosweep-release.jks`（`alias = photosweep`）。证书指纹必须保持 `SHA-256 = 14:BA:73:DC:47:44:A2:BC:34:54:02:08:A7:32:37:E2:8D:B6:F2:A5:10:DD:CD:D6:FA:97:F9:E5:FB:0B:AB:F9`（`CN=PhotoSweep, OU=Personal, O=AsCrovo, L=Beijing, ST=Beijing, C=CN`），换证书将无法覆盖安装；严禁提交 `*.jks`/`local.properties`（提交前 `git ls-files | findstr /i "jks keystore"` 须为空）。
10. **R8 / WorkManager / Hilt**：Release 开启 `isMinifyEnabled` + `isShrinkResources`；`proguard-rules.pro` 保留 Hilt/Room/Media3/Coil/DataStore/Navigation/WorkManager 反射所需类；Manifest 必须保持 `WorkManagerInitializer` 被 `tools:node="remove"` 且 `CleanSweepApp` 提供 `HiltWorkerFactory`，依赖里保留 `ksp("androidx.hilt:hilt-compiler")`，否则 `@HiltWorker` 静默失败。
11. **删除任务/相册/回收站绝不误删照片**：删除任务只删库记录；移除整理相册只缩窄范围并清该相册的决策行；移除目标相册只清配置与 `PENDING_MOVE`（同事务）；回收站彻底删除必须逐项核验文件已不存在，失败保留行可重试。
12. **导航返回栈**：从整理页返回（含物理返回键/重置进度）必须直接回到 `tasks`，不得落回新建任务页；重置后的搜索状态靠 `RESET_SEARCH_RESULT_KEY` 传递。
13. **纯逻辑下沉 `domain/`**：新规则先写无 Android 依赖的 `*Policy` 并补 JVM 单测（`app/src/test`），不要在 5000 行的 `SwiperViewModel` 中堆条件；Composable 只接收具体参数，不传整个 UiState（见 `CONTRIBUTING.md` 的 UDF/State Decoupling 原则）。
14. **扫描等待超时**：`ScanWaitPolicy` 12 s 超时兜底不可去掉，否则 MediaScanner 不回调会永久挂起应用流程；编译器开启 `-Xlint:all` 与 `-Xreport-unused-for-optimization`，勿引入新警告。
15. **构建环境**：`gradle.properties` 固定了本机 JDK 17 路径 `org.gradle.java.installations.paths=...`；`ANDROID_HOME` 未设置时依赖 `local.properties` 的 `sdk.dir`；`compileSdk 36` 需要 build-tools 36。

## 4. 常用构建、测试与发版命令

在 `D:\orca\PhotoSweep` 根目录执行（Windows PowerShell）：

```powershell
# 单元测试（47 类 / 743 个纯 JVM 测试，当前全绿）
.\gradlew.bat testDebugUnitTest
# 可选：只跑某包，如 .\gradlew.bat testDebugUnitTest --tests "com.cleansweep.domain.mover.*"

# Debug 包（保留默认文件名 app-debug.apk，CI/脚本依赖该稳定路径）
.\gradlew.bat assembleDebug     # 产物：app\build\outputs\apk\debug\app-debug.apk

# Release 包（R8 混淆+压缩；文件名 photosweep-v<versionName>-release.apk）
.\gradlew.bat assembleRelease   # 产物：app\build\outputs\apk\release\photosweep-v1.4.1-release.apk

# 发版核验（build-tools 路径按本机 SDK 取，本次为 D:\apps\android-sdk\build-tools\36.0.0）
$bt = "D:\apps\android-sdk\build-tools\36.0.0"
# 1) 签名证书 SHA-256 与历史一致（14ba73dc...babf9）且 v1/v2 校验通过
& "$bt\apksigner.bat" verify --print-certs app\build\outputs\apk\release\photosweep-v1.4.1-release.apk
# 2) versionCode/versionName 与 minSdk/targetSdk
& "$bt\aapt2.exe" dump badging app\build\outputs\apk\release\photosweep-v1.4.1-release.apk | Select-Object -First 4
# 3) 离线红线：INTERNET 必须无输出
& "$bt\aapt2.exe" dump permissions app\build\outputs\apk\release\photosweep-v1.4.1-release.apk | Select-String INTERNET
# 4) 产物完整性
Get-FileHash app\build\outputs\apk\release\photosweep-v1.4.1-release.apk -Algorithm SHA256
```

- 发版前自检：`git ls-files | findstr /i "jks keystore"` 应为空；`git status` 干净；`versionCode`/`versionName` 已递增；README 版本说明已更新（如有）；APK 签名指纹与上述一致。
- 工作约定：只在 `D:\orca\PhotoSweep` 内改动，不 push（除非任务明确要求）；提交信息沿用现有历史风格（`feat:`/`fix:`/`chore:` + 版本号）。
