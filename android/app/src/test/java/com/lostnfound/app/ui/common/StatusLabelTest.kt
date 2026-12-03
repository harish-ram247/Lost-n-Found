package com.lostnfound.app.ui.common

import com.lostnfound.app.testing.item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class StatusLabelTest {

    private val beforeExpiry = Instant.parse("2026-12-10T00:00:00Z")
    private val afterExpiry = Instant.parse("2027-01-05T00:00:00Z") // test items expire 2026-12-31

    @Test
    fun `open and live items have no label`() {
        assertNull(item("1").statusLabel(beforeExpiry))
    }

    @Test
    fun `expired items are labelled`() {
        assertEquals("Expired", item("1").statusLabel(afterExpiry))
    }

    @Test
    fun `a closed status wins over expiry`() {
        assertEquals("Closed", item("1").copy(status = "CLOSED").statusLabel(afterExpiry))
    }
}
