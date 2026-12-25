package io.github.ksvxydv.bunkmath.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeetingUrlParserTest {

    @Test
    fun parse_normalizesValidHttpAndHttpsSchemesCaseInsensitively() {
        assertEquals(
            "https://meet.google.com/abc-defg-hij",
            MeetingUrlParser.parse("  HTTPS://meet.google.com/abc-defg-hij  "),
        )
        assertEquals(
            "http://example.com/Room?Id=AbC",
            MeetingUrlParser.parse("Http://example.com/Room?Id=AbC"),
        )
        assertEquals(
            "https://zoom.us/j/123456789",
            MeetingUrlParser.parse("zoom.us/j/123456789"),
        )
        assertEquals(
            "https://meet.example.com:8443/room",
            MeetingUrlParser.parse("meet.example.com:8443/room"),
        )
    }

    @Test
    fun parse_rejectsDangerousSchemesBlankAndHostlessUrls() {
        assertNull(MeetingUrlParser.parse(null))
        assertNull(MeetingUrlParser.parse(""))
        assertNull(MeetingUrlParser.parse("   "))
        assertNull(MeetingUrlParser.parse("javascript:alert(1)"))
        assertNull(MeetingUrlParser.parse("JAVASCRIPT:alert(1)"))
        assertNull(MeetingUrlParser.parse("file:///etc/passwd"))
        assertNull(MeetingUrlParser.parse("data:text/html,<script>alert(1)</script>"))
        assertNull(MeetingUrlParser.parse("ftp://files.example.com/a"))
        assertNull(MeetingUrlParser.parse("https://"))
        assertNull(MeetingUrlParser.parse("http://"))
        assertNull(MeetingUrlParser.parse("https:///no-host"))
        assertNull(MeetingUrlParser.parse("https://?query=only"))
        assertNull(MeetingUrlParser.parse("."))
        assertNull(MeetingUrlParser.parse("not a url"))
    }
}
