package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginMarketTest {

    @Test
    fun parsesMarketplaceJsonWithStrictFlag() {
        val raw = """
            {
              "name": "测试市场",
              "plugins": [
                {
                  "name": "phone-assistant",
                  "displayName": "手机实用助手",
                  "version": "1.0.0",
                  "description": "轻量手机助手",
                  "author": "Ikmjun",
                  "category": "实用工具",
                  "keywords": ["手机", "工具"],
                  "license": "Apache-2.0",
                  "source": {
                    "url": "https://example.com/phone-assistant.zip",
                    "sha256": "abc123"
                  }
                }
              ]
            }
        """.trimIndent()
        val list = parseMarketplaceJson(raw, CURATED_MARKET_LABEL, strictSha256 = true)
        assertEquals(1, list.size)
        val p = list.single()
        assertEquals("phone-assistant", p.name)
        assertEquals("手机实用助手", p.displayName)
        assertTrue(p.strictSha256)
        assertEquals(PluginReadiness.Ready, p.readiness)
        assertEquals("精选中文推荐", p.group)
    }

    @Test
    fun rejectsMismatchOrMissingSha256WhenStrict() {
        val bad = verifyPluginSha256("aaa", "bbb", strict = true)
        assertTrue(bad is Sha256CheckResult.Rejected)

        val missing = verifyPluginSha256("aaa", "", strict = true)
        assertTrue(missing is Sha256CheckResult.Rejected)

        val ok = verifyPluginSha256("AbC123", "abc123", strict = true)
        assertTrue(ok is Sha256CheckResult.Ok && ok.note.isEmpty())

        val lenient = verifyPluginSha256("aaa", "bbb", strict = false)
        assertTrue(lenient is Sha256CheckResult.Ok && lenient.note.contains("不一致"))
    }

    @Test
    fun classifiesReadinessAndRestrictedGroup() {
        val gmail = MarketplacePlugin(
            name = "gmail",
            displayName = "Gmail",
            version = "0.0.9",
            description = "email",
            author = "Google",
            logo = "",
            marketplace = "官方",
            downloadUrl = "https://example.com/gmail.zip",
            sha256 = "",
        )
        assertEquals(PluginReadiness.NeedsOAuthSetup, gmail.readiness)
        assertEquals(RESTRICTED_GROUP_LABEL, gmail.group)

        val gcal = gmail.copy(name = "gcalendar", displayName = "Google Calendar")
        assertEquals(PluginReadiness.Ready, gcal.readiness)

        val partner = gmail.copy(name = "supabase", displayName = "Supabase", marketplace = "合作方")
        assertEquals(PluginReadiness.NeedsAccount, partner.readiness)
    }

    @Test
    fun mapsCategoryLabelsToChinese() {
        assertEquals("云服务", marketCategoryLabel("Cloud"))
        assertEquals("数据库", marketCategoryLabel("Databases"))
        assertEquals("开发工具", marketCategoryLabel("Developer Tools"))
        assertEquals("Google Workspace", marketCategoryLabel("Google Workspace"))
    }
}
