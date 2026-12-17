## agyapp v0.2.8

Android 端 Google Antigravity CLI 原生客户端。

### 下载哪个？

| 文件 | 大小 | 说明 |
|---|---|---|
| **`app-fast.apk`** ⭐ **推荐** | ~13 MB | 正式使用选这个，体积小、更流畅 |
| `app-debug.apk` | ~27 MB | 调试包，仅供排查问题 |
| `SHA256SUMS.txt` | — | 校验和 |

> ⚠️ 两个包使用同一把固定 Android Debug 证书签名（`d0780cbf…`），仅供测试。
> 从 v0.2.7 起证书固定，v0.2.7 → v0.2.8 可直接覆盖安装，不用卸载。

### 使用前提

- 首次启动需下载 Antigravity 运行时（约 33 MB，解压后 ~242 MB）
- **免 Root 模式必须先装 [Shizuku](https://shizuku.rikka.app/) 并保持运行**，否则 agent 无法启动
- Root 模式无此要求
- 后台虚拟屏需要无障碍权限（悬浮窗预览、手势注入）

---

### 新增

- **Google 插件自定义 OAuth 客户端**：gmail / gdrive / gdocs / gsheets / gslides 被 Google 的受限权限（Restricted Scopes）拒绝授权时，可以在授权弹层里填自己的 Google OAuth Client ID 和 Secret（Google Cloud → 凭据 → OAuth 客户端 ID → 桌面应用），CLI 会走自建客户端登录；填一次自动记住
- **定时任务能力边界真正生效**：任务编辑页补上「设备动作」「MCP 插件」「控屏操作（phone-ctl）」开关；运行中由审批层按任务级 capabilities 拦截——关掉的类别直接拒绝，不会弹窗打扰，后台熄屏也能安全跑
- **应用内「致谢」**：关于应用 → 致谢，列出 Eta（Mangi-11）、DroidGravity、COUI-Kit 的头像、项目链接与感谢语
- **导出诊断包**：关于应用 → 导出诊断包，一键打包设备信息、最近错误、崩溃记录、定时任务列表、设置摘要（脱敏）与最近日志，直接分享给作者排障

### 改进

- 移除冗余的 `onOpenAccountSettings` 回调（与 `onOpenSettings` 重复）
- AGENTS.md 更新：构建环境（Debian 直跑 / FoldAgy 走 chroot）、固定签名说明、发版流程
- 新增 `scripts/bump_version.sh`：一条命令改 versionCode/versionName 并生成更新日志草稿

### 说明

- 本版功能与 v0.2.7 兼容，可直接升级
