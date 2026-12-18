package com.agyapp.client

/**
 * 工具权限预设（参照 DeepSeek Harness 的权限预设：具名档位 + 一句说明 + 危险档位需二次确认）。
 *
 * key 直接对应 CLI settings.json 的 toolPermission：
 * - strict：只读严格
 * - request-review：每次工具调用前弹窗审批
 * - proceed-in-sandbox：沙箱内自动放行
 * - always-proceed：完全权限（所有工具直接执行）
 */
internal data class PermissionPreset(
    val key: String,
    val label: String,
    val desc: String,
    /** 是否需要二次确认（危险档位） */
    val confirm: Boolean = false,
    /** 当前选中时用警示色提示 */
    val danger: Boolean = false,
)

internal object PermissionPresets {
    val all: List<PermissionPreset> = listOf(
        PermissionPreset(
            key = "strict",
            label = "仅可查看",
            desc = "只读，写文件与执行命令都会被拒绝",
        ),
        PermissionPreset(
            key = "request-review",
            label = "每次审批",
            desc = "每次工具调用前都弹窗确认",
        ),
        PermissionPreset(
            key = "proceed-in-sandbox",
            label = "沙箱内自动",
            desc = "沙箱内的操作自动放行，越界操作仍需确认",
        ),
        PermissionPreset(
            key = "always-proceed",
            label = "完全权限",
            desc = "所有工具直接执行，不再弹窗确认",
            confirm = true,
            danger = true,
        ),
    )

    fun of(key: String): PermissionPreset =
        all.firstOrNull { it.key == key } ?: all.first { it.key == "request-review" }
}
