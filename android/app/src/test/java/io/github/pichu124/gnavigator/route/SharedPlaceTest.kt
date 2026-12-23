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

    @Test fun nameOnlyInFinalUrl() = assertEquals("Bến xe Mỹ Đình, 20 Phạm Hùng", SharedPlace.nameInUrl(
        "https://maps.google.com?q=B%E1%BA%BFn+xe+M%E1%BB%B9+%C4%90%C3%ACnh,+20+Ph%E1%BA%A1m+H%C3%B9ng&ftid=0x0:0x0"))
}
