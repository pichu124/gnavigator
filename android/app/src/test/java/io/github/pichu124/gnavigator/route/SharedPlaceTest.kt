package io.github.pichu124.gnavigator.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedPlaceTest {
    private fun at(text: String) = SharedPlace.parse(text).let { it.lat to it.lon }

    @Test fun placePinWinsOverMapCentre() = assertEquals(21.0277 to 105.8342,
        at("https://www.google.com/maps/place/X/@21.01,105.80,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d21.0277!4d105.8342"))

    @Test fun droppedPin() = assertEquals(21.0277 to 105.8342, at("https://maps.google.com/?q=21.0277,105.8342"))
    @Test fun encodedComma() = assertEquals(21.0277 to 105.8342, at("https://www.google.com/maps/search/21.0277,+105.8342?entry=tts"))
    @Test fun geoUri() = assertEquals(21.0277 to 105.8342, at("geo:21.0277,105.8342?z=17"))
    @Test fun plainNumbers() = assertEquals(21.0277 to 105.8342, at("21.0277, 105.8342"))

    @Test fun geoWithLabel() {
        val p = SharedPlace.parse("geo:0,0?q=21.0277,105.8342(H%E1%BB%93%20G%C6%B0%C6%A1m)")
        assertEquals(21.0277, p.lat!!, 1e-9)
        assertEquals("Hồ Gươm", p.name)
    }

    @Test fun nameAndShortLink() {
        val p = SharedPlace.parse("Bến xe Mỹ Đình\nhttps://maps.app.goo.gl/AbCd123")
        assertEquals("Bến xe Mỹ Đình", p.name)
        assertEquals("https://maps.app.goo.gl/AbCd123", p.url)
        assertNull(p.lat)
    }

    // Link chỉ đường dựng theo dạng quen thuộc của Google Maps; tâm bản đồ (@) không phải nơi đến.
    private val dir = "https://www.google.com/maps/dir/Nh%C3%A0/H%E1%BB%93+G%C6%B0%C6%A1m/@21.0100000,105.8000000,13z/data="

    @Test fun directionsLinkGivesTheDestination() {
        assertEquals(21.0287 to 105.8523, at(dir + "!4m9!4m8!1m0!1m5!1m1!1s0x3135ab:0x1!2m2!1d105.8523000!2d21.0287000!3e0"))
        assertEquals("nhiều chặng thì lấy chặng cuối", 21.0287 to 105.8523,
            at(dir + "!4m14!4m13!1m5!1m1!1s0x1:0x1!2m2!1d105.7!2d21.1!1m5!1m1!1s0x3135ab:0x1!2m2!1d105.8523!2d21.0287!3e0"))
    }

    @Test fun directionsLinkWithTypedCoordinates() {
        // Nơi đến gõ bằng số thì phần data chỉ có toạ độ của nơi đi.
        assertEquals(21.0287 to 105.8523, at("https://www.google.com/maps/dir/Nh%C3%A0/21.0287,+105.8523/@21.01,105.80,13z/data=!4m7!4m6!1m5!1m1!1s0x1:0x1!2m2!1d105.7!2d21.1!3e0"))
        assertEquals(21.0287 to 105.8523, at("https://www.google.com/maps/dir//21.0287,105.8523"))
        assertEquals(21.0287 to 105.8523, at("https://www.google.com/maps/dir/21.1,105.7/21.2,105.6/21.0287,105.8523/"))
        assertEquals(21.0287 to 105.8523, at("https://www.google.com/maps/dir/?api=1&origin=21.1,105.7&destination=21.0287,105.8523"))
    }

    @Test fun directionsLinkWithoutCoordinatesGivesTheNameNotTheMapCentre() {
        val p = SharedPlace.parse(dir)
        assertNull(p.lat)
        assertEquals("Hồ Gươm", p.name)
        assertEquals(null to null, at("https://maps.google.com/maps?saddr=A&daddr=B&ll=21.01,105.80"))
        assertEquals("B", SharedPlace.nameInUrl("https://maps.google.com/maps?saddr=A&daddr=B&ll=21.01,105.80"))
    }

    @Test fun pinWinsOverMapCentreInOldLinks() {
        assertEquals(21.0277 to 105.8342, at("https://maps.google.com/maps?ll=21.0100,105.8000&z=15&q=21.0277,105.8342"))
        assertEquals("chỉ có ll thì đành dùng", 21.01 to 105.8, at("https://maps.google.com/maps?ll=21.0100,105.8000&z=15"))
    }

    @Test fun punctuationAroundTheLinkIsNotPartOfIt() {
        val p = SharedPlace.parse("Hẹn ở đây (https://maps.app.goo.gl/AbCd123).")
        assertEquals("https://maps.app.goo.gl/AbCd123", p.url)
        assertEquals("Hẹn ở đây", p.name)
        assertEquals("https://maps.app.goo.gl/AbCd123", SharedPlace.parse("“https://maps.app.goo.gl/AbCd123”, nhé!").url)
        assertEquals("ngoặc có đủ đôi là của link", "https://www.google.com/maps/place/A_(B)", SharedPlace.parse("https://www.google.com/maps/place/A_(B).").url)
    }

    @Test fun badCoordinatesAreIgnored() {
        for (s in listOf("geo:0,0", "geo:0.0,0.0?q=H%", "geo:999.1,999.2", "105.8342, 21.0277", "https://", "", "\n\n", "https://maps.google.com/?q=%%%", "@.,.", "geo:"))
            assertEquals(s, null to null, at(s))
    }

    @Test fun onlyAHouseNumberMakesAnAddress() {
        for (s in listOf("Bến xe Mỹ Đình, 20 Phạm Hùng, Mỹ Đình, Hà Nội", "Số 12A Tràng Thi, Hà Nội", "12/3 Láng Hạ, Đống Đa", "Quán A, Ngõ 5 Láng Hạ, Hà Nội"))
            assertEquals(s, true, SharedPlace.isAddress(s))
        for (s in listOf("Circle K", "Circle K, Cầu Giấy, Hà Nội", "Highlands 24h", "36 Phố phường", "Hồ Gươm", ""))
            assertEquals(s, false, SharedPlace.isAddress(s))
    }

    @Test fun nameOnlyInFinalUrl() = assertEquals("Bến xe Mỹ Đình, 20 Phạm Hùng", SharedPlace.nameInUrl(
        "https://maps.google.com?q=B%E1%BA%BFn+xe+M%E1%BB%B9+%C4%90%C3%ACnh,+20+Ph%E1%BA%A1m+H%C3%B9ng&ftid=0x0:0x0"))
}
