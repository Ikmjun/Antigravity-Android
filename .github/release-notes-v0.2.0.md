## agyapp v0.2.0

Android 端 Google Antigravity CLI 原生客户端。

### 本版内容

**原生界面**
- Compose + COUI 组件规范重构（Group / Item / Switch / ItemValue）
- 设置页新增「开源许可」页，列出 11 项第三方组件

**双运行时环境**
- **Root**：数据在 `/data/local/tmp/agy`，命令经 `su` 执行，全功能
- **免 Root**：数据在应用沙箱，不调用 `su`，通过 Shizuku 执行 agent

**插件市场**
- 一键下载 / 安装 / 授权 / 启停
- 插件 CLI 网络修复：`/etc/resolv.conf` 等长 patch + DNS 自适应

**账号**
- 按邮箱哈希去重，同一账号不再重复出现
- 新增「退出登录」

**工程**
- 原子文件写入、日志脱敏、子进程流排空
- 崩溃日志落盘

### APK 说明

| 文件 | 说明 |
|---|---|
| `app-debug.apk` | 调试包，含调试信息，体积较大（约 25 MB） |
| `app-fast.apk` | 性能包，`debuggable=false`，Compose 无调试开销，更流畅（约 12 MB） |

> ⚠️ 两个包均使用 **Android Debug 证书**签名，仅供测试。自行发布请用 `AGY_KEYSTORE` 等环境变量提供自己的签名。

### 使用前提

- 首次启动需下载 Antigravity 运行时（约 33 MB，解压 ~242 MB）
- 免 Root 模式需要 [Shizuku](https://shizuku.rikka.app/) 已启动并授权
- Root 模式需要 KernelSU / Magisk 等 root 环境

### 校验

```
d8755f3ac9b4d36ec2c6e6f5a4e7c1a1a5fb9bbfc6e9c6ea3e5b8a2b0e1e2b21  app-debug.apk
```

（实际校验值见下方 SHA256SUMS 附件）
