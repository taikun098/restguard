# restguard · 休息提醒（答题解锁）

给老安卓机顶盒（实测 Hi3798M / Android 4.4.2）用的**家长手动控制的休息提醒** App。

到点用全屏悬浮层盖住孩子的视频，孩子用遥控器**数字键 1/2/3** 答对连续 N 道题才放开；
放开后给 M 分钟，之后按设定间隔再弹。家长点「停止」要输密码。

不用电脑做后端，纯一台盒子独立运行；开机自动启动，设完自动回桌面。

## 功能

- 全屏遮挡：`TYPE_SYSTEM_ALERT` + `PixelFormat.TRANSLUCENT`，盖住上层任何 App，BACK / HOME 都盖得住
- 答题解锁：遥控器数字键 1/2/3 判题，答错清零并换新题，连对够数就解锁
- 科目：0=数学 1=语文 2=英语 3=混合（混合时每题随机抽科）
- 题库：数学二年级（加/减/乘/整除除法，程序生成）、语文 40 道、英语 32 道（固定题库）
- 年级：1/2/3 只影响数学难度，语文英语固定二年级水平
- 家长界面：改参数、显示真实运行状态与倒计时、点「开始/保存」不重置计时、设完 2 秒自动回桌面
- 停止要密码（默认 1234）
- 开机自启：`BOOT_COMPLETED` / `QUICKBOOT_POWERON` / `REBOOT` 三种广播都认
- 计时用单调时钟 `SystemClock.elapsedRealtime()`，不受开机时系统时间未对时影响

## 目录

```
src/com/family/restguard/QuizService.java    核心服务：悬浮层 + 题库 + 判题 + 计时
src/com/family/restguard/MainActivity.java   家长参数界面
src/com/family/restguard/BootReceiver.java   开机自启
AndroidManifest.xml                          minSdk 19 / targetSdk 19
build.ps1                                    无 Gradle 的一键构建脚本
```

## 构建（Windows，不需要 Android Studio / Gradle）

依赖：JDK 17、Android SDK 的 `platforms;android-19` + `build-tools;30.0.3`。

```powershell
# 改 build.ps1 顶部的 JAVA_HOME / SDK 路径后
.\build.ps1
```

流程：`aapt2 link` → `javac` → `jar` → `d8` → .NET `ZipFile` 补 dex → `zipalign` → `apksigner` → `verify`，
产出 `out\restguard.apk`。

签名用的 keystore 不进仓库（在本地自行生成）：

```powershell
keytool -genkeypair -keystore restguard.jks -alias rg -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass ****** -keypass ****** -dname "CN=restguard"
```

## 安装

不自己编译的话，仓库里已带编译好的安装包：**`restguard-v1.4.apk`**（24967 字节，已用 v1/v2/v3 签名）。

```powershell
adb connect <盒子IP>:5555
adb install -r out\restguard.apk
```

或用 U 盘拷贝 apk，在盒子的文件管理器里点开安装（Android 4.4 的 `SYSTEM_ALERT_WINDOW` 不需要手动授权）。

装完打开 App 设一次参数，点「开始/保存」，2 秒后自动回桌面，之后不用再管。

## 配置项（SharedPreferences `cfg`）

| 键 | 默认 | 含义 |
|---|---|---|
| `grade` | 2 | 年级 1/2/3（只影响数学） |
| `subject` | 0 | 科目 0数学 1语文 2英语 3混合 |
| `required` | 3 | 连对几道才解锁 |
| `unlockMin` | 5 | 答对后放开几分钟 |
| `delayMin` | 15 | 之后每隔几分钟再弹 |
| `pin` | 1234 | 停止密码 |
| `autoboot` | true | 开机自动开始 |
| `running` | — | 服务是否在计时 |
| `nextPopUp` | — | 下次弹出的时刻（`elapsedRealtime` 毫秒） |
| `overlayUp` | — | 本次弹出时刻（`elapsedRealtime` 毫秒） |
| `lastPopAt` | — | 上次弹出时刻（系统时间，仅记录） |

## 命令行快捷用法

```powershell
# 立刻弹一次
adb shell am startservice -n com.family.restguard/.QuizService --es cmd pop
# 指定科目/年级弹（不用摸遥控器）
adb shell am startservice -n com.family.restguard/.QuizService --es cmd pop --ei subject 1 --ei grade 2
# 只启动计时
adb shell am startservice -n com.family.restguard/.QuizService
# 看当前配置
adb shell cat /data/data/com.family.restguard/shared_prefs/cfg.xml
```

## 踩过的坑（改代码前值得看一眼）

1. **悬浮层画不出来**：`LayoutParams.format` 传 `0` 会 `Could not lock surface` / `nativeLockCanvas` 抛异常，
   必须用 `PixelFormat.TRANSLUCENT`。
2. **刚开机系统时间是 2014 年**：用 `System.currentTimeMillis()` 记"下次弹出"会落到错误时刻，
   统一改 `SystemClock.elapsedRealtime()`。
3. **界面状态骗人**：不要只看配置里的 `running` 标记，用 `ActivityManager.getRunningServices()` 查服务是否真在跑。
4. **点「开始」把倒计时重置**：已在计时时只保存参数，不重启 `schedule()`。
5. **`d8.bat` 静默退出**：`PATH` 里没 java 时它直接 `goto :EOF`，改用
   `java -cp lib\d8.jar com.android.tools.r8.D8`。
6. **`7z a` 不能向已存在的 APK 追加 dex**：用 .NET `ZipFile` 的 Update 模式补进去。

## 已知限制

- Hi3798M 的硬解只注册 H.264/MPEG4，**H.265 / 4K 只能软解，必卡**（与本 App 无关，是 SoC 能力）
- 语文 40 道 / 英语 32 道是固定题库，玩久了会重复
- Android 4.4 的悬浮窗不需要运行时授权；8.0+ 需另开"显示在其他应用上层"
