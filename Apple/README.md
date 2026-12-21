# 轨迹核对 · iPhone 工程

使用 SwiftUI、Core Location 和 Foundation 编写，无需安装第三方包。最低系统目标为 iOS 16，测试设备需要与所装的 Xcode 版本兼容。此压缩包是源代码，没有嵌入个人签名证书、设备标识或开发者账号。

## 真机运行

1. 在 Mac 上安装并首次运行完整 Xcode，完成 iOS 组件安装。打开 TrailCheck.xcodeproj。
2. 在 Xcode 设置里登录自己的 Apple 账号。选择 TrailCheck 目标，在 Signing & Capabilities 中将 Team 设为自己的开发团队或 Personal Team。工程已选择自动签名。
3. 连接并解锁 iPhone。选择该设备作为运行目标，按 ⌘R。若系统提示需要信任或开发者模式，按苹果系统提示操作。
4. 先用 GPX 分析页打开 Samples 中的普通文本或 CDATA 文件。两者均应显示约 1.112 公里、1 分钟。这是几何测试样本，不是实际跑步成绩。

苹果运行说明见 https://developer.apple.com/documentation/xcode/running-your-app-in-simulator-or-on-a-device 。

## 范围

- 户外记录需用户主动开始。在授权后使用精确位置并请求运动期间的后台位置更新，结束后停止定位。轨迹保存在本机应用支持目录，可单独删除。未实际验证 iPhone 锁屏、定位和耗电表现。
- GPX 采用原生 XML 解析，支持分段和混合 CDATA 时间。导入只供查看，不计入本机历史。轨迹图使用相对坐标，没有在线底图。
- 规则文件页可分享 62 条域名规则，供支持 AdGuard 语法的工具自行导入。它不会启用 iOS VPN。没有成绩同步、账号登录或虚假里程生成功能。
- Mac 版与 iPhone 共用代码。Mac 版用于 Apple 芯片、macOS 14 以上的本地验证，使用临时本地签名，没有经 Apple 公证。Mac 不具备与 iPhone 相同的 GPS 测试条件。

## 验证

已在 Mac 上编译共享界面，检查工程 plist、文件引用、scheme 目标及 iOS 条件编译分支语法。没有用 iOS SDK 编译、签名或安装。Tests/results.txt 记录本机 16 项检查结果。解压后在本目录复测可运行以下命令。

```sh
swiftc -swift-version 5 Track.swift Tests/main.swift -o ./TrailTests
./TrailTests
```

## 来源

轨迹逻辑基于已有本地工程，改写为 Swift。相关原作者 YanamiNeko，https://github.com/liing6666/Sports-simulation 及 https://github.com/love-zhang-hua/sports-world-campus-run ，相关衍生成果按 GPX-LICENSE.txt 的 CC BY-NC 4.0 条款限非商业使用。规则来源 https://github.com/xyj19/ydsjxy-adblock ，规则版本 1.7.0，许可见 Rules-LICENSE.txt。
