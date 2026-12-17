package com.v2ray.ang.ui.main

import com.v2ray.ang.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SitePageTest {
    @Test fun numericStaffAndLegacyFlags() {
        fun staff(json: String) = com.v2ray.ang.handler.AccountMapping.staff(com.google.gson.JsonParser.parseString(json).asJsonObject)
        assertEquals(true,staff("""{"is_staff":1}"""))
        assertEquals(false,staff("""{"is_staff":0}"""))
        assertEquals(true,staff("""{"staff":true}"""))
    }
    @Test
    fun supportTicketStatusesMatchSiteStates() {
        assertEquals(R.string.site_ticket_open, supportTicketStatusResource("open"))
        assertEquals(R.string.site_ticket_closed, supportTicketStatusResource("closed"))
        assertEquals(R.string.site_ticket_answered, supportTicketStatusResource("answered"))
        assertEquals(R.string.site_ticket_answered, supportTicketStatusResource("replied"))
        assertEquals(R.string.site_ticket_open, supportTicketStatusResource("pending"))
    }
}
