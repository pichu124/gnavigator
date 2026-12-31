package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.TestRoads
import io.github.pichu124.gnavigator.safety.TestRoads.lat
import io.github.pichu124.gnavigator.safety.TestRoads.lon
import io.github.pichu124.gnavigator.safety.TestWay
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chọn giữa vài tuyến, và giữ tuyến đã chọn khi phải tính lại. */
class RouteChoicesTest {
    private fun way(name: String, vararg pts: Pair<Double, Double>, flags: Int = 0, cls: Int = 6) = TestWay(name, flags, 50, 2, *pts, roadClass = cls)

    // Từ nút tây (0,0) sang nút đông (6000,0): thẳng, vòng phía bắc, hoặc vòng rất xa phía nam.
    private val start = way("Đầu", -500.0 to 0.0, 0.0 to 0.0)
    private val end = way("Cuối", 6000.0 to 0.0, 6500.0 to 0.0)
    private val straight = way("Phố Thẳng", 0.0 to 0.0, 2000.0 to 0.0, 4000.0 to 0.0, 6000.0 to 0.0)
    private val bow = way("Phố Vòng", 0.0 to 0.0, 0.0 to 700.0, 2000.0 to 700.0, 4000.0 to 700.0, 6000.0 to 700.0, 6000.0 to 0.0)
    private val far = way("Phố Xa", 0.0 to 0.0, 0.0 to -3000.0, 0.0 to -6000.0, 3000.0 to -6000.0, 6000.0 to -6000.0, 6000.0 to -3000.0, 6000.0 to 0.0)

    private fun router(ways: List<TestWay>) = Router(RoadGraph(TestRoads.data(ways)), Vehicle.CAR)
    private val from = -400.0
    private val to = 6400.0
    private fun Router.go(wish: Wish = Wish()) = route(lat(0.0), lon(from), null, lat(0.0), lon(to), "Đích", wish)!!
    private fun Router.rest(best: Route) = others(best, lat(0.0), lon(from), null, lat(0.0), lon(to), "Đích")

    private fun roads(r: Route, ways: List<TestWay>) = r.ways.map { ways[it].name }.toSet()

    @Test fun offersAnotherReasonableRoute() {
        val ways = listOf(start, end, straight, bow, far)
        val r = router(ways)
        val best = r.go()
        assertEquals(setOf("Đầu", "Phố Thẳng", "Cuối"), roads(best, ways))
        val others = r.rest(best)
        assertEquals("tuyến quá xa thì không đưa ra", listOf(setOf("Đầu", "Phố Vòng", "Cuối")), others.map { roads(it, ways) })
        assertEquals(listOf("Phố Thẳng", "Phố Vòng"), RouteChoices.names(listOf(best) + others, TestRoads.data(ways)))
    }

    @Test fun nearlyTheSameRouteIsNotOffered() {
        // Chỉ khác một đoạn tránh ngắn.
        val hop = way("Đoạn tránh", 2000.0 to 0.0, 2000.0 to 60.0, 2300.0 to 60.0, 2300.0 to 0.0)
        val split = way("Phố Thẳng", 0.0 to 0.0, 2000.0 to 0.0, 2300.0 to 0.0, 4000.0 to 0.0, 6000.0 to 0.0)
        val r = router(listOf(start, end, split, hop))
        assertTrue(r.rest(r.go()).isEmpty())
    }

    @Test fun alleysAreNotUsedAsTheRouteName() {
        val alley = way("Ngõ 42", 0.0 to 0.0, 0.0 to 700.0, 3000.0 to 700.0, 6000.0 to 700.0, 6000.0 to 0.0, flags = 8, cls = 12)
        val ways = listOf(start, end, alley)
        assertFalse("Ngõ 42" in RouteChoices.names(listOf(router(ways).go()), TestRoads.data(ways)))
    }

    @Test fun onlyRoadHasNoOthers() {
        val r = router(listOf(start, end, straight))
        assertTrue(r.rest(r.go()).isEmpty())
    }

    @Test fun longMotorwayAlwaysHasAnOrdinaryRoadChoice() {
        val motorway = way("Cao tốc", 0.0 to 0.0, 2000.0 to 0.0, 4000.0 to 0.0, 6000.0 to 0.0, cls = 0)
        val old = way("Đường cũ", 0.0 to 0.0, 0.0 to 1500.0, 3000.0 to 1500.0, 6000.0 to 1500.0, 6000.0 to 0.0)
        val ways = listOf(start, end, motorway, old)
        val r = router(ways)
        val best = r.go()
        assertTrue("Cao tốc" in roads(best, ways))
        val other = r.rest(best).single()
        assertFalse("Cao tốc" in roads(other, ways))
        assertTrue(other.wish.noMotorway)
        assertEquals(listOf("Cao tốc", "Đường cũ"), RouteChoices.names(listOf(best, other), TestRoads.data(ways)))
    }

    @Test fun recalculatingKeepsTheChosenRoute() {
        val ways = listOf(start, end, straight, bow)
        val r = router(ways)
        val chosen = r.rest(r.go()).single()
        // Đi lệch ngay đầu tuyến rồi tính lại: vẫn theo tuyến đã chọn chứ không kéo về tuyến nhanh nhất.
        assertTrue("Phố Vòng" in roads(r.go(chosen.sameAgain()), ways))
        // Tuyến nhanh nhất thì cứ tính như thường.
        assertTrue("Phố Thẳng" in roads(r.go(r.go().sameAgain()), ways))
    }

    @Test fun recalculatingAvoidsTheMotorwayAgain() {
        val motorway = way("Cao tốc", 0.0 to 0.0, 2000.0 to 0.0, 4000.0 to 0.0, 6000.0 to 0.0, cls = 0)
        val ways = listOf(start, end, motorway, bow)
        val r = router(ways)
        val chosen = r.go(Wish(noMotorway = true))
        assertEquals(setOf("Đầu", "Phố Vòng", "Cuối"), roads(chosen, ways))
        assertTrue(chosen.sameAgain().noMotorway)
    }

    @Test fun motorwayIsStillUsedWhenThereIsNoOtherWay() {
        val motorway = way("Cao tốc", 0.0 to 0.0, 3000.0 to 0.0, 6000.0 to 0.0, cls = 0)
        val ways = listOf(start, end, motorway)
        assertTrue("Cao tốc" in roads(router(ways).go(Wish(noMotorway = true)), ways))
    }

    @Test fun theChosenRouteIsTheOneThatArrivesFirst() {
        // Đường trên cao dài hơn 1,6 lần nhưng không có đèn đỏ: giờ đến sớm hơn thì phải được chọn.
        val city = way("Phố", 0.0 to 0.0, 2000.0 to 0.0, 4000.0 to 0.0)
        val fast = way("Trên cao", 0.0 to 0.0, 0.0 to 1200.0, 2000.0 to 1200.0, 4000.0 to 1200.0, 4000.0 to 0.0, cls = 0)
        val ways = listOf(start, city, fast, way("Cuối", 4000.0 to 0.0, 4500.0 to 0.0))
        val r = router(ways)
        fun go(wish: Wish) = r.route(lat(0.0), lon(-400.0), null, lat(0.0), lon(4400.0), "Đích", wish)!!
        val best = go(Wish())
        assertTrue("${best.seconds} giây", best.seconds <= go(Wish(noMotorway = true)).seconds)
        assertEquals(setOf("Đầu", "Trên cao", "Cuối"), roads(best, ways))
    }

    @Test fun countsCamerasAlongTheRoute() {
        val d = TestRoads.data(listOf(start, end, straight, bow), cams = listOf(
            Triple(1000.0, 5.0, 0), Triple(3000.0, -10.0, 2), Triple(3000.0, 700.0, 0), Triple(6450.0, 0.0, 0)))
        val best = Router(RoadGraph(d), Vehicle.CAR).go()
        assertEquals("camera trên đường khác và sau nơi đến thì không tính", 2, RouteChoices.cameras(best, d))
    }

    @Test fun countsTrafficLightsTheRouteReallyPasses() {
        // Ngã tư rộng: hai vạch dừng cách nhau 40 m trên cùng một đường là một lần đèn.
        val main = way("Chính", 0.0 to 0.0, 1000.0 to 0.0, 1040.0 to 0.0, 2000.0 to 0.0, 3000.0 to 0.0)
        val under = way("Dưới cầu", 2500.0 to -500.0, 2500.0 to 0.0, 2500.0 to 500.0)
        val lights = listOf(1000.0 to 0.0, 1040.0 to 0.0, 2000.0 to 0.0, 2500.0 to 0.0)
        val d = TestRoads.data(listOf(main, under), lights = lights)
        val r = Router(RoadGraph(d), Vehicle.CAR).route(lat(0.0), lon(100.0), null, lat(0.0), lon(2900.0), "Đích")!!
        assertEquals("đèn của đường dưới cầu không tính", 2, RouteChoices.lights(r, d))
    }
}
