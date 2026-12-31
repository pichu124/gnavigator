package io.github.pichu124.gnavigator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudLayoutTest {
    private fun inside(b: Box, r: Box) = b.left >= r.left && b.right <= r.right && b.top >= r.top && b.bottom <= r.bottom

    /** Mọi cỡ máy, dọc và ngang, có tai thỏ và thanh điều hướng bên: không thẻ, nút nào đè nhau hay lọt ra ngoài. */
    @Test fun nothingOverlapsOnAnyScreen() {
        val screens = listOf(411 to 891, 360 to 640, 360 to 800, 891 to 411, 800 to 360, 640 to 360, 1280 to 800)
        for ((w, h) in screens) for (dp in listOf(1f, 2f, 2.75f)) for ((cutL, cutR) in listOf(0 to 0, 40 to 48, 48 to 0))
            for (strip in listOf(76, 126, 152)) for (sheet in listOf(80, 108, 160)) for (camera in listOf(null, 900f)) for (n in 0..3)
                for (limit in listOf(true, false)) for (speed in listOf(true, false)) for (left in 0..2) for (recenter in listOf(true, false)) {
                    if (w > h && (strip == 152 || sheet == 160)) continue // ngang thì rộng, chỉ dẫn và bảng đều một dòng
                    val room = Box(cutL * dp, (24 + strip + 8) * dp, (w - cutR) * dp, (h - sheet) * dp)
                    val l = HudLayout(room, dp, limit, speed, camera?.times(dp), List(n) { 700 * dp }, left, recenter)
                    val all = listOfNotNull(l.speedBox, l.cameraBox, l.recenterBox) + l.signBoxes + l.buttons
                    val what = "$w x $h, dp $dp, lề $cutL $cutR, biển $strip, bảng $sheet, $all"
                    for (a in all) assertTrue("lọt ra ngoài: $a; $what", inside(a, room))
                    for (i in all.indices) for (j in 0 until i) assertFalse("$i đè $j; $what", all[i].hits(all[j]))
                    assertEquals(left, l.buttons.size)
                }
    }

    /** Màn dọc bình thường: vẫn ở chỗ quen thuộc. */
    @Test fun portraitKeepsItsPlaces() {
        val l = HudLayout(Box(0f, 158f, 411f, 750f), 1f, true, true, 200f, listOf(150f, 150f), 2, true)
        assertEquals(Box(12f, 158f, 92f, 292f), l.speedBox)
        assertEquals(Box(199f, 158f, 399f, 236f), l.cameraBox)
        assertEquals(listOf(Box(249f, 244f, 399f, 300f), Box(249f, 308f, 399f, 364f)), l.signBoxes)
        assertEquals(listOf(Box(12f, 682f, 68f, 738f), Box(12f, 614f, 68f, 670f)), l.buttons)
        assertEquals(Box(343f, 682f, 399f, 738f), l.recenterBox)
    }

    /** Camera hiện ra hay mất đi thì nút phải đứng yên. */
    @Test fun buttonsDoNotJump() {
        val room = Box(30f, 158f, 850f, 303f)
        fun at(camera: Float?, signs: List<Float>) = HudLayout(room, 1f, true, true, camera, signs, 2, true).let { it.buttons + it.recenterBox }
        assertEquals(at(null, emptyList()), at(300f, listOf(200f)))
    }
}
