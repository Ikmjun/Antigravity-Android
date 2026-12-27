package com.agyapp.client.scheduler

/**
 * 定时任务字符串表。文案逐条取自 Eta 的 values-b+zh+Hans/strings_scheduled.xml，与上游保持一致；
 * 资源 id 用本地常量替代，避免把 Eta 的整套资源体系搬进来。
 */
internal object R {
    /** 复数资源（中文没有单复数之分，取值时统一用复数文案）。 */
    object plurals {
        const val scheduled_interval_days = 1001
        const val scheduled_interval_hours = 1002
        const val scheduled_interval_minutes = 1003
        const val scheduled_next_run_in_minutes = 1004
    }

    object string {
        const val scheduled_cron_unset = 1
        const val scheduled_date_time_short = 2
        const val scheduled_day_list_separator = 3
        const val scheduled_error_cron_invalid = 4
        const val scheduled_error_cron_no_future_run = 5
        const val scheduled_error_interval_out_of_range = 6
        const val scheduled_error_invalid_timezone = 7
        const val scheduled_error_once_time_in_past = 8
        const val scheduled_error_once_time_required = 9
        const val scheduled_error_time_out_of_range = 10
        const val scheduled_error_weekly_days_required = 11
        const val scheduled_interval_hours_minutes = 12
        const val scheduled_next_run_day_after_tomorrow = 13
        const val scheduled_next_run_soon = 14
        const val scheduled_next_run_today = 15
        const val scheduled_next_run_tomorrow = 16
        const val scheduled_next_run_unscheduled = 17
        const val scheduled_preset_evening_briefing_name = 18
        const val scheduled_preset_evening_briefing_prompt = 19
        const val scheduled_preset_evening_briefing_subtitle = 20
        const val scheduled_preset_evening_briefing_title = 21
        const val scheduled_preset_morning_digest_name = 22
        const val scheduled_preset_morning_digest_prompt = 23
        const val scheduled_preset_morning_digest_subtitle = 24
        const val scheduled_preset_morning_digest_title = 25
        const val scheduled_preset_web_watcher_name = 26
        const val scheduled_preset_web_watcher_prompt = 27
        const val scheduled_preset_web_watcher_subtitle = 28
        const val scheduled_preset_web_watcher_title = 29
        const val scheduled_preset_weekly_review_name = 30
        const val scheduled_preset_weekly_review_prompt = 31
        const val scheduled_preset_weekly_review_subtitle = 32
        const val scheduled_preset_weekly_review_title = 33
        const val scheduled_schedule_cron = 34
        const val scheduled_schedule_daily = 35
        const val scheduled_schedule_once_unset = 36
        const val scheduled_schedule_weekdays = 37
        const val scheduled_schedule_weekends = 38
        const val scheduled_schedule_weekly_days = 39
        const val scheduled_schedule_weekly_generic = 40
        const val scheduled_skip_misfire_policy = 41
        const val scheduled_skip_misfire_window_expired = 42
        const val scheduled_skip_quiet_hours = 43
        const val scheduled_weekday_short_fri = 44
        const val scheduled_weekday_short_mon = 45
        const val scheduled_weekday_short_sat = 46
        const val scheduled_weekday_short_sun = 47
        const val scheduled_weekday_short_thu = 48
        const val scheduled_weekday_short_tue = 49
        const val scheduled_weekday_short_wed = 50
        const val scheduled_error_quiet_hours_conflict = 51
    }
}

internal object AppStrings {
    private val TABLE: Map<Int, String> = mapOf(
        1 to "未配置",
        2 to "%1\$d月%2\$d日 %3\$s",
        3 to "、",
        4 to "Cron 表达式无效，需为 5 段格式（分 时 日 月 周），例如 0 9 * * 1-5",
        5 to "该 Cron 表达式在未来 4 年内没有可触发的时间",
        6 to "固定间隔需在 %1\$d 分钟到 7 天之间",
        7 to "时区标识无效：%1\$s",
        8 to "一次性任务的触发时间必须晚于当前时间",
        9 to "请设置一次性任务的触发时间",
        10 to "时间超出有效范围",
        11 to "请至少选择一个重复星期",
        12 to "每 %1\$d 小时 %2\$d 分钟",
        13 to "后天 %1\$s",
        14 to "即将运行",
        15 to "今天 %1\$s",
        16 to "明天 %1\$s",
        17 to "未排期",
        18 to "每日晚间简报",
        19 to "整理一份简洁清晰的今日晚间简报：\\n1. 检查今天的重要通知记录，挑出我可能忽略、需要跟进的事项（忽略营销广告和无关系统提示）；\\n2. 查看明天的日历安排，列出关键时间点与需要提前准备的事；\\n3. 简要点评今天的应用使用分布（如有权限）。\\n输出控制在一屏可读完的篇幅，重点前置。",
        20 to "汇总今天错过的重要通知、应用使用与明日日程",
        21 to "每日晚间简报",
        22 to "工作日晨间早报",
        23 to "为我准备今日晨间早报：\\n1. 查看今天的日历日程与待办提醒；\\n2. 结合当前位置或常用城市查询今天天气与穿衣/出行建议；\\n3. 如果长期记忆中有我正在持续关注的项目或主题，顺带提醒关键进展。\\n语气自然简练，直接给重点。",
        24 to "结合今日日程、当地天气与关注动态生成晨间要点",
        25 to "工作日晨间早报",
        26 to "网页动态雷达",
        27 to "请帮我巡检目标网页的最新动态（请在此替换为你要盯的网址或主题）：\\n- 读取当前页面最新内容，与任务小记事本中记录的上次状态对比；\\n- 如果没有任何实质更新，调用 scheduled_task_report 标记 no_change 保持静默；\\n- 如果发现新公告、价格变动或状态变化，更新小记事本并用简短结论汇报具体变动内容。",
        28 to "定时巡检指定网页，有变化立刻通知，无变化静默",
        29 to "网页动态雷达",
        30 to "每周手机复盘",
        31 to "帮我做一次轻量级的本周复盘：\\n1. 汇总本周的应用使用时长变化与主要耗时应用；\\n2. 检查设备存储空间和明显的大文件/异常占用（如当前权限允许）；\\n3. 总结 3 条具体、不空泛的下周优化建议。\\n客观陈述观察到的事实，不要过度臆测。",
        32 to "周日晚总结本周应用时长、存储空间与记忆整理",
        33 to "每周手机与习惯复盘",
        34 to "Cron · %1\$s",
        35 to "每天 %1\$s",
        36 to "一次性任务",
        37 to "工作日 %1\$s",
        38 to "周末 %1\$s",
        39 to "每%1\$s %2\$s",
        40 to "每周 %1\$s",
        41 to "已错过预定触发时间，按策略跳过",
        42 to "错过触发时间超过补跑窗口，已跳过",
        43 to "当前处于免打扰时段，已跳过本次执行",
        44 to "周五",
        45 to "周一",
        46 to "周六",
        47 to "周日",
        48 to "周四",
        49 to "周二",
        50 to "周三",
        51 to "所选触发时间总是落在免打扰时段内，请调整时间或关闭免打扰",
    )

    /** 与 Eta 的 AppStrings.get 同签名：优先本地资源表，缺失时回落到调用点给出的默认文案。 */
    fun get(resId: Int, fallback: String, vararg args: Any?): String {
        val fmt = TABLE[resId] ?: fallback
        return if (args.isEmpty()) fmt else runCatching { String.format(fmt, *args) }.getOrDefault(fmt)
    }

    /** 与 Eta 的 AppStrings.quantity 同签名：中文没有单复数，直接用复数文案格式化。 */
    fun quantity(resId: Int, quantity: Int, one: String, other: String, vararg args: Any?): String {
        val fmt = if (quantity == 1) one else other
        return if (args.isEmpty()) fmt else runCatching { String.format(fmt, *args) }.getOrDefault(fmt)
    }
}
