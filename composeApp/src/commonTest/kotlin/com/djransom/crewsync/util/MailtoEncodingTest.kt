package com.djransom.crewsync.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class MailtoEncodingTest {
    @Test
    fun encodesEverythingThatWouldBreakAMailtoLink() {
        assertEquals("a%20b%26c%3Dd%0A%23", percentEncodeForMailto("a b&c=d\n#"))
        assertEquals("Daily-Report_1.pdf~", percentEncodeForMailto("Daily-Report_1.pdf~"))
        assertEquals("%C3%A9", percentEncodeForMailto("é"))
    }

    @Test
    fun aLinkWithATokenStaysInTheBody() {
        val link = mailtoWithLinks(listOf("https://x/o/a.pdf?alt=media&token=1" to "A.pdf", "https://x/o/b.jpg?alt=media&token=2" to "B.jpg"), "2 files", "")
        assertTrue(link.startsWith("mailto:?subject=2%20files&body="))
        assertEquals(1, link.count { it == '&' }, "only the & between subject and body is left unencoded")
        assertFalse(link.contains("\n"))
    }

    @Test
    fun twoFilesWithTheSameNameDontOverwriteEachOther() {
        assertEquals(
            listOf("Report.pdf", "Report (2).pdf", "report (3).PDF", "photo", "photo (2)"),
            uniqueFileNames(listOf("Report.pdf", "Report.pdf", "report.PDF", "photo", "photo"))
        )
    }
}
