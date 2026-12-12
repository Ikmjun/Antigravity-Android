## agyapp v0.2.1

Android 端 Google Antigravity CLI 原生客户端。本版 APK **由 GitHub Actions 自动构建**。

### 下载哪个？

| 文件 | 大小 | 说明 |
|---|---|---|
| **`app-fast.apk`** ⭐ **推荐** | ~12 MB | `debuggable=false`，无 Compose 调试开销，**更流畅、体积更小** |
| `app-debug.apk` | ~24 MB | 调试包，含调试信息，**仅供排查问题用** |
| `SHA256SUMS.txt` | 159 B | 校验和 |

> ⚠️ 两个包均使用 **Android Debug 证书**签名，仅供测试，请勿用于正式分发。

### 功能

**原生界面**
- Compose + COUI 组件规范（Group / Item / Switch / ItemValue）
- 设置页内置「开源许可」页，列出全部第三方组件

**双运行时**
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
- GitHub Actions 自动构建 + tag 触发发布

### 使用前提

- 首次启动需下载 Antigravity 运行时（约 33 MB，解压后 ~242 MB）
- 免 Root 模式需要 [Shizuku](https://shizuku.rikka.app/) 已启动并授权
- Root 模式需要 KernelSU / Magisk 等 root 环境

### 校验

```bash
sha256sum -c SHA256SUMS.txt
```
