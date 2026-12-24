package com.agyapp.client

/**
 * 应用使用到的第三方开源组件与其许可证。
 * 修改依赖时请同步更新这里（build.gradle.kts 与 OSS_LICENSES.md 保持一致）。
 */
internal data class OssComponent(
    val name: String,
    val version: String,
    val license: String,
    val url: String,
    val note: String = "",
)

internal object OssLicenses {

    /** 本应用自身的许可证。 */
    const val APP_LICENSE = "GNU General Public License v3.0"
    const val APP_LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

    /** 致谢条目：项目/作者、头像、链接、感谢语。 */
    data class Acknowledgement(
        val name: String,
        val author: String,
        val url: String,
        val license: String,
        val thanks: String,
        val avatarUrl: String = "",
    )

    val acknowledgements: List<Acknowledgement> = listOf(
        Acknowledgement(
            name = "Eta",
            author = "Mangi-11",
            url = "https://github.com/Mangi-11/Eta",
            license = "GPL-3.0",
            thanks = "本应用的虚拟屏控制、定时任务与触感反馈等部分代码移植自 Eta。感谢作者的开源与出色工作。",
            avatarUrl = "https://github.com/Mangi-11.png",
        ),
        Acknowledgement(
            name = "DroidGravity",
            author = "dharshan-X",
            url = "https://github.com/dharshan-X/droidgravity",
            license = "Apache-2.0",
            thanks = "Utils.kt 部分实现与 resolv.conf 重定向思路参考该项目。",
            avatarUrl = "https://github.com/dharshan-X.png",
        ),
        Acknowledgement(
            name = "COUI-Kit",
            author = "itoseo",
            url = "https://github.com/itoseo/COUI-Kit",
            license = "MPL-2.0",
            thanks = "界面组件库，本应用的视觉规范与组件都来自它。",
            avatarUrl = "https://github.com/itoseo.png",
        ),
    )

    val components: List<OssComponent> = listOf(
        OssComponent(
            name = "AndroidX Core",
            version = "1.19.1",
            license = "Apache-2.0",
            url = "https://developer.android.com/jetpack/androidx",
        ),
        OssComponent(
            name = "AndroidX Activity Compose",
            version = "1.12.0",
            license = "Apache-2.0",
            url = "https://developer.android.com/jetpack/androidx/releases/activity",
        ),
        OssComponent(
            name = "Jetpack Compose（Foundation / Runtime / UI / Animation）",
            version = "1.13.0",
            license = "Apache-2.0",
            url = "https://developer.android.com/jetpack/compose",
        ),
        OssComponent(
            name = "Jetpack Compose Material 3",
            version = "1.5.0",
            license = "Apache-2.0",
            url = "https://developer.android.com/jetpack/compose",
        ),
        OssComponent(
            name = "COUI / COUI Icons（界面组件库，含源码副本）",
            version = "17.0.0",
            license = "MPL-2.0",
            url = "https://github.com/itoseo/COUI-Kit",
            note = "仓库内 COUI-Kit/ 为其源码副本；MPL-2.0：修改其源文件需以同许可证公开该文件",
        ),
        OssComponent(
            name = "Coil（图片加载，含 SVG 支持）",
            version = "2.7.0",
            license = "Apache-2.0",
            url = "https://github.com/coil-kt/coil",
        ),
        OssComponent(
            name = "ML Kit 中文文本识别",
            version = "16.0.1",
            license = "Google APIs Terms / ML Kit Terms",
            url = "https://developers.google.com/ml-kit/terms",
            note = "端侧 OCR 兜底；受 Google ML Kit 服务条款约束",
        ),
        OssComponent(
            name = "Shizuku API / Provider",
            version = "13.1.5",
            license = "Apache-2.0",
            url = "https://github.com/RikkaApps/Shizuku-API",
            note = "免 Root 模式下以 shell 身份执行 agent",
        ),
        OssComponent(
            name = "AndroidHiddenApiBypass",
            version = "6.2",
            license = "Apache-2.0",
            url = "https://github.com/LSPosed/AndroidHiddenApiBypass",
            note = "虚拟屏隐藏 API 调用豁免（DisplayManagerGlobal / IActivityManager 等）",
        ),
        OssComponent(
            name = "Kotlin 标准库",
            version = "随构建工具链",
            license = "Apache-2.0",
            url = "https://github.com/JetBrains/kotlin",
        ),
        OssComponent(
            name = "Eta（代码移植：虚拟屏 / 定时任务 / 触感）",
            version = "—",
            license = "GPL-3.0",
            url = "https://github.com/Mangi-11/Eta",
            note = "虚拟屏、定时任务、触感等代码移植自 Eta（Mangi-11/Eta，GPL-3.0）；本应用因此整体以 GPL-3.0 发布",
        ),
        OssComponent(
            name = "DroidGravity",
            version = "代码移植（AtomicFileWriter / SensitiveDataRedactor / StreamDrain）",
            license = "Apache-2.0",
            url = "https://github.com/dharshan-X/droidgravity",
            note = "已移植为 Kotlin 实现；resolv.conf 相对路径 patch 思路亦参考该项目",
        ),
        OssComponent(
            name = "Google Antigravity CLI",
            version = "运行时按需下载，未随应用分发",
            license = "Google 服务条款",
            url = "https://antigravity.google/",
            note = "本应用仅作为客户端，不含其二进制",
        ),
        OssComponent(
            name = "Lobe Icons（模型提供商品牌图标）",
            version = "1.107.0（@lobehub/icons-static-svg）",
            license = "MIT",
            url = "https://github.com/lobehub/lobe-icons",
            note = "仅图标 SVG 转成 VectorDrawable 随应用分发",
        ),
    )
}
