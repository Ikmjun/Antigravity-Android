## agyapp v0.2.6

**许可证修正版本。** 本版本将项目许可证从 Apache-2.0 更正为 **GPL-3.0**，并补充对 Eta 项目的归属说明。

### 为什么改许可证

agyapp 的虚拟屏控制（`virtualdisplay/`）、定时任务（`scheduler/`、`scheduled/`）以及触感反馈（`AgentHaptics.kt`）等部分代码移植自 **Eta**（https://github.com/Mangi-11/Eta）。Eta 以 **GPL-3.0** 开源，GPL-3.0 具有传染性：衍生作品整体必须以 GPL-3.0 发布。此前的 Apache-2.0 声明与这一事实不符，现予修正。

### 变更内容

- `LICENSE` 更换为 GNU General Public License v3.0 全文
- `NOTICE` 新增 Eta（Mangi-11/Eta）的归属说明：来源、作者、许可证、移植的模块清单
- `OSS_LICENSES.md`、应用内「设置 → 运行环境与关于 → 开源许可」新增 Eta 条目，并将本应用许可证显示改为 GPL-3.0
- `README.md` 许可证链接改为 GPL-3.0
- 「关于应用」页新增「许可证 GPL-3.0」条目，点击查看 GPL-3.0 全文

### 下载哪个？

| 文件 | 说明 |
|---|---|
| **`app-fast.apk`** ⭐ **推荐** | 正式使用选这个，体积小、更流畅 |
| `app-debug.apk` | 调试包，仅供排查问题 |
| `SHA256SUMS.txt` | 校验和 |

> ⚠️ 两个包均使用 Android Debug 证书签名，仅供测试。

代码功能与 v0.2.5 完全一致，仅许可证与文档变更。
