package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class PleesTest {
    private val header = "sid,start,stop,rating"
    private fun parse(csv: String) = readPleesCsv(csv.byteInputStream(), 1000)

    @Test fun preservesMultilineCommentsAndIgnoresExternalIds() {
        val rows = parse("\uFEFF$header,comment,wakes,health_connect_id,health_connect_version\r\n" +
            "1,100,200,3,\"Quiet, \"\"late\"\"\n#Dream\",2,external,7\r\n2,300,400,0,,0,,0\r\n")
        assertEquals(Night(100, 200, rating = 3, note = "Quiet, \"late\"\n#Dream\nWake-ups: 2", tags = "#dream"), rows.first())
        assertEquals(Night(300, 400, note = "Wake-ups: 0"), rows.last())
    }

    @Test fun readsOlderBackupsWithoutInventingWakeCounts() {
        assertEquals(Night(100, 200, rating = 5), parse("$header\n0,100,200,5").single())
        assertEquals("nap", parse("$header,comment\n0,100,200,0,nap").single().note)
    }

    @Test fun rejectsPrettyIncompleteOrCorruptFiles() {
        for (csv in listOf(header, "sid,start,stop,length,rating\n1,10,20,10,4", "$header\n1,10,20,4\n2,30,0,1",
            "$header\n1,5,1001,1", "$header\n1,5,10,6", "$header,comment\n1,10,20,1,\"open",
            "$header,comment\n1,10,20,1,\"closed\"oops", "$header,comment,wakes\n1,10,20,1,,-1")) {
            assertTrue(runCatching { parse(csv) }.isFailure)
        }
    }
}
