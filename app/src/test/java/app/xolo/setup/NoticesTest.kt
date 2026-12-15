package app.xolo.setup

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The About screen shows the copy in assets: it must match the one at the top of the repo. */
class NoticesTest {
    @Test fun noticesCopyMatches() {
        val main = File("../THIRD_PARTY_NOTICES.md").readText()
        val copy = File("src/main/assets/THIRD_PARTY_NOTICES.md").readText()
        assertEquals("Copy THIRD_PARTY_NOTICES.md to app/src/main/assets/", main, copy)
    }
}
