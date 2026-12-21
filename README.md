# TrailCheck · 轨迹核对

在 Android 手机上记录户外路线，查看累计里程，并在本机分析 GPX 文件。还可以单独开启运动世界的广告域名过滤。

**[下载 Android v1.3 安装包](https://github.com/hjbn8jm286-jpg/TrailCheck/releases/download/v1.3.0/TrailCheck-1.3.0.apk)** · [版本说明与校验值](https://github.com/hjbn8jm286-jpg/TrailCheck/releases/tag/v1.3.0) · [Apple 实验工程](Apple/README.md)

这是独立开发的第三方辅助工具，与运动世界官方无隶属关系。无需登录校园账号，不上传跑步数据，不同步或修改学校成绩。

<p align="center">
  <img src="docs/images/run.png" alt="户外记录首页" width="30%">
  <img src="docs/images/gpx.png" alt="本地 GPX 轨迹分析" width="30%">
  <img src="docs/images/filter.png" alt="运动世界 DNS 过滤测试" width="30%">
</p>

截图来自 Android 15 模拟器，展示各功能加入时的界面。过滤计数来自测试程序。

## 使用

| 功能 | 操作与限制 |
| --- | --- |
| 户外记录 | 在开阔处点击「开始记录」，允许精确定位。锁屏时由前台服务继续记录，点击「结束并保存」停止定位。可回看最近 30 次轨迹，累计里程统计全部保留的记录。 |
| GPX 分析 | 选择不超过 8 MiB 的 UTF-8 GPX 文件。支持多段轨迹、普通时间和 CDATA 时间。缺少有效时间时只显示距离，导入不增加累计里程。 |
| 广告过滤 | 需要 Android 10 以上和已启用的运动世界校园应用。点击「开启过滤」并授权本地 VPN。用完点击「关闭过滤」。 |
| 里程演示 | 仅在演示页面预览数字变化，数据标明为演示，不写入历史、不生成轨迹、不能导出或上传。 |

### 权限与隐私

- 轨迹记录存放在应用私有数据库。删除记录或清除应用数据会移除相应历史。定位精度、信号中断和系统省电限制会影响测距。
- 广告过滤默认关闭。开启会占用系统 VPN 通道，可能中断已有 VPN。仅将目标应用的指定 DNS 查询交给本地服务，未命中规则的查询交回系统解析。应用不安装证书、不解密 HTTPS、不向远程 VPN 服务器转发流量。
- 内置 62 条域名规则。缓存、同域广告、加密 DNS 和直连 IP 可能无法过滤。规则也可能误拦正常内容，出现问题时请关闭过滤。计数表示 DNS 查询次数。

## 安装与验证

安装包使用项目测试证书签名，包名为 `local.gpx.checks`。声明最低系统为 Android 8，GPX 分析需要支持 WebAssembly 和 File.arrayBuffer 的较新系统 WebView。已在 Android 15 ARM64 模拟器测试，实体手机的户外精度、后台续航和官方应用的广告展示效果尚未验证。

与 APK 一起下载 `SHA256SUMS.txt`，在同一目录运行以下命令。

```sh
shasum -a 256 -c SHA256SUMS.txt
```

## 从源码构建

在 Apple 芯片 Mac 上使用 JDK 21、Android SDK Platform 35、Build Tools 35.0.0、Rust、Python 3、OpenSSL 和 zip。构建脚本默认从 `~/Library/Android/sdk` 读取 SDK，也支持 `ANDROID_HOME`。Kotlin 编译依赖优先使用本机 Gradle 缓存，缺少时从 Maven Central 下载。

```sh
rustup target add wasm32-unknown-unknown
cargo test --locked --release --lib
mkdir -p build/tests
javac -d build/tests android/Meter.java tests/MeterTest.java
java -cp build/tests local.gpx.checks.MeterTest
bash build.sh
```

本地生成的文件为 `build/GPX-Demo.apk`。脚本会在 build 下生成本机测试密钥，私钥和密码文件请勿提交。自行构建的包与发布包签名不同，不能互相覆盖安装。

[测试范围](docs/TESTING.md) · [组件来源与许可](NOTICE.txt) · [非商业许可](LICENSE)

## Apple 版本

[Apple 目录](Apple/)包含 SwiftUI 移植工程。共享代码已在 Mac 上编译，尚未用 iOS SDK 构建或在 iPhone 上测试。该版本提供规则文件分享，没有集成 Android 本地 VPN。
