package com.agyapp.client

import org.junit.Assert.*
import org.junit.Test

class TaskPlanTest {
    @Test fun acpEvents() {
        val entries = """[{"content":"构建","status":"in_progress","priority":"medium"}]"""
        val expected = listOf(TaskItem("构建", "in_progress"))
        for (event in listOf(
            """{"sessionUpdate":"plan","entries":$entries}""",
            """{"sessionUpdate":"plan_update","plan":{"type":"items","entries":$entries}}""",
            """{"sessionUpdate":"tool_call","title":"agy_plan: update_plan","rawInput":{"server":"agy_plan","tool":"update_plan","arguments":{"plan":[{"step":"构建","status":"inProgress"}]}}}"""
        )) assertEquals(expected, acpPlanItems(org.json.JSONObject(event)))
        assertNull(acpPlanItems(org.json.JSONObject("""{"sessionUpdate":"plan_update","plan":{"type":"text"}}""")))
    }

    @Test fun codexPlan() {
        val items = parseTaskPlan("update_plan", """{"explanation":"x","plan":[
            {"step":"读","status":"completed"},{"step":"改","status":"in_progress"},
            {"step":"测","status":"pending"}]}""")!!
        assertEquals(listOf(TaskItem("读", "completed"), TaskItem("改", "in_progress"),
            TaskItem("测", "pending")), items)
        assertEquals(items, readTaskItems(items.toTaskArray()))
    }

    @Test fun aliases() {
        assertEquals(listOf(TaskItem("写", "completed")),
            parseTaskPlan("todo_write", """{"todos":[{"content":"写","status":"done"}]}"""))
        assertEquals("in_progress", parseTaskPlan("Run update_steps",
            """{"steps":[{"text":"写","status":"in-progress"}]}""")!!.single().status)
        assertEquals("pending", parseTaskPlan("task_plan",
            """{"items":[{"title":"写","status":"unknown"}]}""")!!.single().status)
    }

    @Test fun invalid() {
        assertNull(parseTaskPlan("update_plan", "{bad"))
        assertNull(parseTaskPlan("update_plan", """{"plan":[{}]}"""))
        assertNull(parseTaskPlan("other", """{"plan":[{"step":"写"}]}"""))
    }
}
