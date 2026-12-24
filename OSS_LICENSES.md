# 第三方开源组件许可

本应用（agyapp）以 **GNU General Public License v3.0（GPL-3.0）** 发布，因其包含移植自 GPL-3.0 项目 Eta 的代码。

下列组件以各自许可证分发，本文件与应用内「设置 → 运行环境与关于 → 开源许可」保持一致。

| 组件 | 版本 | 许可证 | 项目地址 |
|---|---|---|---|
| AndroidX Core | 1.19.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| AndroidX Activity Compose | 1.12.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/activity |
| Jetpack Compose（Foundation / Runtime / UI / Animation） | 1.13.0 | Apache-2.0 | https://developer.android.com/jetpack/compose |
| Jetpack Compose Material 3 | 1.5.0 | Apache-2.0 | https://developer.android.com/jetpack/compose |
| COUI / COUI Icons（含源码副本） | 17.0.0 | MPL-2.0 | https://github.com/itoseo/COUI-Kit |
| Coil（含 SVG） | 2.7.0 | Apache-2.0 | https://github.com/coil-kt/coil |
| ML Kit 中文文本识别 | 16.0.1 | Google ML Kit Terms | https://developers.google.com/ml-kit/terms |
| Shizuku API / Provider | 13.1.5 | Apache-2.0 | https://github.com/RikkaApps/Shizuku-API |
| AndroidHiddenApiBypass | 6.2 | Apache-2.0 | https://github.com/LSPosed/AndroidHiddenApiBypass |
| DroidGravity（代码移植） | — | Apache-2.0 | https://github.com/dharshan-X/droidgravity |
| Eta（代码移植） | — | GPL-3.0 | https://github.com/Mangi-11/Eta |
| Kotlin 标准库 | 随工具链 | Apache-2.0 | https://github.com/JetBrains/kotlin |
| Google Antigravity CLI | 运行时下载，不随应用分发 | Google 服务条款 | https://antigravity.google/ |
| Lobe Icons（`@lobehub/icons-static-svg`） | 1.107.0 | MIT | https://github.com/lobehub/lobe-icons |

## 说明

- **Eta 使用 GPL-3.0**：虚拟屏（`virtualdisplay/`）、定时任务（`scheduler/`、`scheduled/`）、触感（`AgentHaptics.kt`）等移植自 Eta（https://github.com/Mangi-11/Eta），受 GPL-3.0 约束，因此本应用整体以 GPL-3.0 发布。

- **COUI 使用 MPL-2.0**：若修改其源文件，需以同许可证公开被修改的文件；本应用通过源码复合构建使用，未修改其源文件。
- **ML Kit** 受 Google ML Kit 服务条款约束，仅用于端侧 OCR 兜底。
- **Google Antigravity CLI** 由应用在运行时按需下载，本仓库不包含其二进制。
- **Lobe Icons** 采用 MIT 许可，仅取其中的单色品牌 SVG（`icons/*.svg`）转换为 Android VectorDrawable（`res/drawable/ic_provider_*.xml`），由 `scripts/svg2vector.py` 生成，图标本身版权归各品牌所有。
