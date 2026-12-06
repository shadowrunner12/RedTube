package io.sadaftube.app

import io.sadaftube.app.data.importexport.SubscriptionImportParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionImportParserTest {

    @Test
    fun `parses Google Takeout CSV with BOM and quoted commas`() {
        val csv = "\uFEFFChannel Id,Channel Url,Channel Title\n" +
            "UC_x5XG1OV2P6uZZ5FSM9Ttw,http://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw,\"Google, Developers\"\n" +
            "UCBJycsmduvYEL83R_U4JriQ,https://www.youtube.com/channel/UCBJycsmduvYEL83R_U4JriQ,MKBHD\n" +
            "UC_x5XG1OV2P6uZZ5FSM9Ttw,http://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw,Duplicate\n"

        val parsed = SubscriptionImportParser.parse(csv)
        assertEquals(2, parsed.size)
        assertEquals("UC_x5XG1OV2P6uZZ5FSM9Ttw", parsed[0].id)
        assertEquals("Google, Developers", parsed[0].name)
        assertEquals("UCBJycsmduvYEL83R_U4JriQ", parsed[1].id)
        assertEquals("MKBHD", parsed[1].name)
    }

    @Test
    fun `parses Google Takeout JSON array`() {
        val json = """
            [
              {
                "snippet": {
                  "title": "کانال فارسی نمونه",
                  "resourceId": { "channelId": "UC1234567890abcdef" }
                }
              }
            ]
        """.trimIndent()

        val parsed = SubscriptionImportParser.parse(json)
        assertEquals(1, parsed.size)
        assertEquals("UC1234567890abcdef", parsed[0].id)
        assertEquals("کانال فارسی نمونه", parsed[0].name)
    }

    @Test
    fun `parses NewPipe JSON format`() {
        val json = """
            {
              "app_version": "0.27.0",
              "subscriptions": [
                {
                  "service_id": 0,
                  "url": "https://www.youtube.com/channel/UC9-y-6csu5WGm29I7JiwpnA",
                  "name": "Computerphile"
                }
              ]
            }
        """.trimIndent()

        val parsed = SubscriptionImportParser.parse(json)
        assertEquals(1, parsed.size)
        assertEquals("UC9-y-6csu5WGm29I7JiwpnA", parsed[0].id)
        assertEquals("Computerphile", parsed[0].name)
    }

    @Test
    fun `handles empty and malformed input gracefully`() {
        assertTrue(SubscriptionImportParser.parse("").isEmpty())
        assertTrue(SubscriptionImportParser.parse("{invalid json").isEmpty())
        assertTrue(SubscriptionImportParser.parse("bad,row,without,uc").isEmpty())
    }
}
