package io.github.pichu124.gnavigator

import org.junit.Assert.assertEquals
import org.junit.Test

class ReportLogTest {
    @Test fun lineMatchesHeader() {
        val l = ReportLog.line(1_700_000_000_123, ReportLog.Kind.GONE_SIGN, 21.0, 105.5, 89.6, 42, 60, "Phố\tThử\nNghiệm")
        assertEquals("2023-11-14T22:13:20Z\tGONE_SIGN\t21.000000\t105.500000\t90\t42\t60\tPhố Thử Nghiệm", l)
        // hai cột đầu của dòng đầu là tên và phiên bản tệp
        assertEquals(ReportLog.HEADER.split("\t").size - 2, l.split("\t").size)
    }

    @Test fun standingStillHasNoHeading() =
        assertEquals("", ReportLog.line(0, ReportLog.Kind.OTHER, 1.0, 2.0, null, 0, 0, "").split("\t")[4])
}
