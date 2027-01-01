package io.github.pichu124.gnavigator.link

import org.junit.Assert.assertEquals
import org.junit.Test

class RelayTest {
    private var clock = 0L
    private val out = mutableListOf<Map<String, Any>>()
    private val relay = Relay(send = { out.add(it) }, now = { clock }, keepAliveMs = 10_000)

    private fun g(d: Int) = mapOf<String, Any>("k" to "g", "m" to "R", "d" to d)
    private fun s(lim: Int) = mapOf<String, Any>("k" to "s", "lim" to lim)
    private val turn = mapOf<String, Any>("k" to "a", "p" to "R")
    private fun cmd(x: String) = mapOf<String, Any>("k" to "c", "x" to x)

    /** Những gì đã gửi, không kể tin xoá tuyến cũ đi kèm chỉ dẫn đầu tiên. */
    private fun sentButBlankRoute() = out.filter { !(it["k"] == "r" && it["id"] == 0) }

    @Test fun skipsDuplicateUntilKeepAlive() {
        relay.offer(g(300)); relay.onComplete(true)
        clock = 5_000
        relay.offer(g(300))
        assertEquals(1, out.size)
        clock = 10_000
        relay.offer(g(300))
        assertEquals(2, out.size)
    }

    @Test fun keepsOnlyLatestOfEachKindWhileBusy() {
        relay.offer(g(300)); relay.offer(g(290)); relay.offer(s(50)); relay.offer(g(280))
        assertEquals(1, out.size)
        relay.onComplete(true); relay.onComplete(true); relay.onComplete(true)
        assertEquals("dẫn đường và tốc độ đi chung", listOf(g(300), s(50) + g(280)), out)
        assertEquals(1, relay.skipped)
    }

    @Test fun alertGoesFirstButExpires() {
        relay.offer(g(300)); relay.offer(g(290)); relay.offer(turn)
        relay.onComplete(true)
        assertEquals(turn, out[1])
        relay.offer(turn)
        clock = 5_000
        relay.onComplete(true)
        assertEquals(g(290), out[2])
        relay.onComplete(true)
        assertEquals(3, out.size)
    }

    @Test fun repeatedAlertsAreNotDuplicates() {
        relay.offer(turn); relay.onComplete(true); relay.offer(turn)
        assertEquals(2, out.size)
    }

    @Test fun resendsSameContentAfterFailure() {
        relay.offer(g(300)); relay.onComplete(false)
        relay.offer(g(300))
        assertEquals(2, out.size)
        assertEquals(1, relay.failed)
    }

    @Test fun recoversWhenCallbackNeverComes() {
        relay.offer(g(300))
        clock = 11_000
        relay.offer(g(200))
        assertEquals(listOf(g(300), g(200)), out)
    }

    @Test fun keepAliveRepeatsStateAndStopsAfterEnd() {
        relay.offer(g(300)); relay.onComplete(true)
        relay.keepAlive(); relay.onComplete(true) // xoá tuyến cũ
        out.clear()
        relay.offer(g(301)); relay.onComplete(true)
        clock = 9_000
        relay.keepAlive()
        assertEquals(1, out.size)
        clock = 10_000
        relay.keepAlive(); relay.onComplete(true)
        assertEquals(listOf(g(301), g(301)), out)
        relay.offer(cmd("end")); relay.onComplete(true)
        clock = 30_000
        relay.keepAlive()
        assertEquals(3, out.size)
    }

    @Test fun keepAliveStillWorksAfterFailure() {
        relay.offer(g(300)); relay.onComplete(false)
        clock = 10_000
        relay.keepAlive()
        assertEquals(2, out.size)
    }

    @Test fun endingGuidanceKeepsSpeed() {
        relay.offer(s(50)); relay.onComplete(true)
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(cmd("end")); relay.onComplete(true)
        clock = 20_000
        relay.keepAlive()
        assertEquals(s(50), out.last())
    }

    @Test fun reconnectResendsWholeState() {
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(s(50)); relay.onComplete(true)
        out.clear()
        relay.reset(); relay.onComplete(true)
        assertEquals(listOf(s(50) + g(300)), sentButBlankRoute())
    }

    @Test fun lostMergedMessageLosesBoth() {
        relay.offer(turn); relay.offer(g(300)); relay.offer(s(50)); relay.onComplete(true)
        assertEquals(s(50) + g(300), out.last())
        relay.onComplete(false)
        relay.offer(s(50)); relay.onComplete(true)
        assertEquals("tốc độ chưa tới nên phải gửi lại", s(50), out.last())
        relay.offer(g(300))
        assertEquals(g(300), out.last())
    }

    @Test fun slowLinkStillCarriesPosition() {
        for (n in 0 until 30) {
            relay.offer(g(1000 - n)); relay.offer(s(n)); relay.offer(b(0, n / 10, n % 10))
            relay.onComplete(true)
        }
        assertEquals(true, out.count { "lim" in it } >= 14)
        assertEquals(true, out.count { it["k"] == "b" } >= 14)
    }

    @Test fun endAndStopAreBothDelivered() {
        relay.offer(g(300)); relay.offer(s(50))
        relay.offer(cmd("end")); relay.offer(cmd("stop"))
        relay.onComplete(true); relay.onComplete(true); relay.onComplete(true)
        assertEquals(listOf(g(300), cmd("end"), cmd("stop")), out)
    }

    @Test fun isCurrentUntilReplacedOrEnded() {
        relay.offer(g(300))
        assertEquals(true, relay.isCurrent(g(300)))
        relay.offer(g(200))
        assertEquals(false, relay.isCurrent(g(300)))
        relay.offer(cmd("end"))
        assertEquals(false, relay.isCurrent(g(200)))
    }

    private fun r(id: Int, i: Int) = mapOf<String, Any>("k" to "r", "id" to id, "i" to i)
    private fun finish() = repeat(20) { relay.onComplete(true) }

    @Test fun allRouteChunksAreDeliveredAfterGuidance() {
        relay.offer(s(50))
        for (i in 0..2) relay.offer(r(1, i))
        relay.offer(g(300))
        finish()
        assertEquals(listOf(s(50), g(300), r(1, 0), r(1, 1), r(1, 2)), out)
    }

    @Test fun newRouteReplacesOldChunksAndReconnectResendsOnlyNew() {
        for (i in 0..2) relay.offer(r(1, i))
        relay.offer(r(2, 0))
        finish()
        assertEquals(listOf(r(1, 0), r(2, 0)), out)
        out.clear()
        relay.reset(); finish()
        assertEquals(listOf(r(2, 0)), out)
    }

    @Test fun endForgetsRoute() {
        relay.offer(g(300)); relay.offer(r(1, 0)); finish()
        relay.offer(cmd("end")); finish()
        out.clear()
        relay.reset(); finish()
        assertEquals("chỉ nhắc lại là hết dẫn đường", listOf(cmd("end")), out)
    }

    @Test fun routeStillArrivesWhenGuidanceNeverStops() {
        for (i in 0..3) relay.offer(r(1, i))
        // Mỗi lần gửi xong đã có sẵn chỉ dẫn và tốc độ mới.
        for (n in 0 until 15) {
            relay.offer(g(1000 - n)); relay.offer(s(n))
            relay.onComplete(true)
        }
        assertEquals(listOf(0, 1, 2, 3), out.filter { it["k"] == "r" }.map { it["i"] })
        assertEquals(true, out.count { it["k"] == "g" } >= 4)
    }

    @Test fun lostRouteIsSentAgainButNotForever() {
        val r = mapOf<String, Any>("k" to "r", "id" to 7, "i" to 0, "of" to 1, "q" to emptyList<Int>())
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(r); relay.onComplete(false)
        clock = 2_000
        relay.keepAlive()
        assertEquals(listOf(g(300), r, r), out)
        relay.onComplete(true)
        clock = 4_000
        relay.keepAlive()
        assertEquals("tới nơi rồi thì thôi", 3, out.size)

        relay.offer(r + ("id" to 8)); relay.onComplete(false)
        repeat(20) { clock += 2_000; relay.keepAlive(); relay.onComplete(false) }
        assertEquals(1 + 5, out.count { it["id"] == 8 })
        assertEquals("vẫn nhắc lại chỉ dẫn trong lúc tuyến gửi hỏng", 1 + 4, out.count { it == g(300) })
    }

    private fun b(layer: Int, id: Int, i: Int) = mapOf<String, Any>("k" to "b", "l" to layer, "id" to id, "i" to i)

    @Test fun mapPiecesArriveAfterEverythingElse() {
        relay.offer(s(50))
        for (i in 0..1) relay.offer(b(1, 5, i))
        for (i in 0..1) relay.offer(b(0, 4, i))
        relay.offer(r(1, 0)); relay.offer(g(300))
        assertEquals(true, relay.mapWaiting(0))
        finish()
        assertEquals(listOf(s(50), g(300), r(1, 0), b(0, 4, 0), b(0, 4, 1), b(1, 5, 0), b(1, 5, 1)), out)
        assertEquals(false, relay.mapWaiting(0))
    }

    private fun p(n: Int) = mapOf<String, Any>("v" to 1, "k" to "p", "q" to listOf(n, n))

    /** Một khối là đủ để màn hết trống, camera chờ thêm một lượt được; các khối sau của mảnh thì không gấp bằng. */
    @Test fun firstChunkOfTheWatchedLayerLeads() {
        relay.mapFocus = 1
        relay.offer(s(50))
        relay.offer(b(0, 4, 0)); relay.offer(p(1))
        for (i in 0..1) relay.offer(b(1, 5, i))
        finish()
        assertEquals(listOf(s(50), b(1, 5, 0), p(1), b(1, 5, 1), b(0, 4, 0)), out.toList())
        out.clear(); relay.mapHidden = true
        relay.offer(s(60)); relay.offer(b(1, 6, 0)); relay.offer(p(2)); finish()
        assertEquals("trang bản đồ đóng thì như cũ", listOf(s(60), p(2), b(1, 6, 0)), out.toList())
    }

    /** App đồng hồ vừa mở thì tuyến đã phải đợi mảnh gần; đừng bắt nó đợi thêm mảnh sau và danh sách camera thứ hai. */
    @Test fun waitingRouteIsNotOvertaken() {
        relay.mapFocus = 1
        relay.offer(s(50)); relay.offer(b(1, 5, 0)); relay.offer(p(1)); relay.offer(r(1, 0)); finish()
        assertEquals(listOf(s(50), p(1), r(1, 0), b(1, 5, 0)), out.toList())
        out.clear()
        relay.offer(s(60)); relay.offer(p(2)); relay.offer(r(2, 0)); finish()
        assertEquals(listOf(s(60), r(2, 0), p(2)), out.toList())
    }

    @Test fun watchedLayerGoesFirstButNotForever() {
        relay.offer(s(50))
        relay.offer(b(0, 4, 0)); relay.offer(b(2, 6, 0)); clock = 1_000
        for (i in 0..1) relay.offer(b(1, 5, i))
        relay.mapFocus = 1
        finish()
        assertEquals(listOf(s(50), b(1, 5, 0), b(1, 5, 1), b(0, 4, 0), b(2, 6, 0)), out.toList())
        out.clear()
        relay.offer(s(60)); relay.offer(b(0, 7, 0)); clock = 42_000
        for (i in 0..1) relay.offer(b(1, 8, i))
        finish()
        assertEquals("chờ quá 40 giây thì đi trước các khối sau", listOf(s(60), b(1, 8, 0), b(0, 7, 0), b(1, 8, 1)), out.toList())
    }

    @Test fun nothingIsWatchedWhileTheMapIsClosed() {
        relay.mapFocus = 2
        assertEquals(2, relay.watchedLayer())
        relay.mapHidden = true
        assertEquals(null, relay.watchedLayer())
    }

    @Test fun firstChunkIsToldApartFromTheRest() {
        relay.offer(s(50))
        for (i in 0..1) relay.offer(b(0, 4, i))
        assertEquals(true, relay.mapFirstWaiting(0))
        relay.onComplete(true); relay.onComplete(true)
        assertEquals(false, relay.mapFirstWaiting(0))
        assertEquals(true, relay.mapWaiting(0))
    }

    @Test fun newMapPieceReplacesOnlyItsOwnLayer() {
        relay.offer(s(50))
        for (i in 0..2) relay.offer(b(0, 1, i))
        relay.offer(b(1, 2, 0))
        relay.offer(b(0, 3, 0))
        finish()
        assertEquals(listOf(s(50), b(0, 3, 0), b(1, 2, 0)), out)
    }

    @Test fun stoppingForgetsTheMap() {
        relay.offer(b(0, 1, 0)); finish()
        relay.offer(cmd("stop")); finish()
        out.clear()
        relay.reset(); finish()
        assertEquals("chỉ nhắc lại là đã dừng", listOf(cmd("stop")), out)
    }

    @Test fun lostMapPieceIsSentAgain() {
        relay.offer(b(0, 1, 0)); relay.onComplete(false)
        clock = 2_000
        relay.keepAlive()
        assertEquals(listOf(b(0, 1, 0), b(0, 1, 0)), out)
    }

    @Test fun watchAppOpenedLateGetsEverythingWithoutLosingAnAlert() {
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(b(0, 1, 0)); repeat(8) { relay.onComplete(false); clock += 2_000; relay.keepAlive() }
        relay.offer(s(50)); relay.offer(turn)
        out.clear()
        relay.resend()
        finish()
        assertEquals(turn, out.first())
        assertEquals(setOf(turn, s(50) + g(300), b(0, 1, 0)), sentButBlankRoute().toSet())
    }

    @Test fun positionSaysHowOldItWillBe() {
        val at = s(50) + ("kmh" to 30)
        relay.offer(at); clock = 700; relay.onComplete(true)
        assertEquals("lần đầu đoán nửa giây", 500, out.last()["w"])
        relay.offer(turn); relay.offer(at + ("kmh" to 31))
        clock = 1_000; relay.onComplete(true)
        val w = out.last()["w"] as Int
        assertEquals("chờ 300 ms rồi mới đi", true, w in 700..900)
        clock = 1_500; relay.onComplete(true)
        relay.offer(at + ("kmh" to 31))
        assertEquals("tuổi của vị trí không tính là nội dung mới", 3, out.size)
    }

    /** Đường truyền chậm: mỗi thông điệp mất [sendMs]. Trả về những thông điệp đã tới nơi. */
    private fun drive(seconds: Int, sendMs: Int, eachSecond: (Int) -> Unit): List<Map<String, Any>> {
        var arrived = 0
        var busy = 0
        for (ms in 0 until seconds * 1000 step 100) {
            clock = ms.toLong()
            if (out.size > arrived) busy += 100
            if (busy >= sendMs) { busy = 0; arrived++; relay.onComplete(true) }
            if (ms % 1000 == 0) eachSecond(ms / 1000)
        }
        return out.take(arrived)
    }

    @Test fun repeatedGreetingsDoNotRestartTheMap() {
        val got = drive(90, 1_500) { t ->
            relay.offer(g(5000 - t)); relay.offer(s(50) + ("kmh" to t))
            if (t == 0) { for (i in 0..5) relay.offer(b(0, 1, i)); for (i in 0..3) relay.offer(b(1, 2, i)) }
            if (t % 10 == 3) relay.resend() // đồng hồ chưa đủ mảnh nên chào mỗi 10 giây
        }
        assertEquals("mọi khối phải tới dù đồng hồ chào liên tục", 10, got.filter { it["k"] == "b" }.toSet().size)
    }

    @Test fun alertDoesNotDelayGuidance() {
        relay.offer(b(0, 1, 0))
        relay.offer(turn); relay.offer(g(50)); relay.offer(s(50))
        for (i in 1..3) relay.offer(b(0, 1, i))
        repeat(3) { relay.onComplete(true) }
        assertEquals(listOf(b(0, 1, 0), turn, s(50) + g(50)), out.take(3))
    }

    @Test fun oldPositionIsNeverSentAsNew() {
        relay.offer(s(50) + ("kmh" to 60)); relay.onComplete(true)
        clock = 10_000; relay.keepAlive(); finish()
        assertEquals("mất GPS: nhắc lại vị trí cũ thì phải nói là đã cũ", 2, out.count { it["k"] == "s" })
        assertEquals(6_000, out.last { it["k"] == "s" }["w"])
        clock = 12_000; relay.resend(); finish()
        assertEquals(3, out.count { it["k"] == "s" })
        assertEquals(6_000, out.last { it["k"] == "s" }["w"])
    }

    @Test fun lostGpsDoesNotMakeTheOldPositionNew() {
        relay.offer(s(50) + ("kmh" to 60)); relay.onComplete(true)
        clock = 12_000
        relay.offer(s(50) + ("kmh" to -1)); finish()
        assertEquals("vẫn là chỗ cũ, không thì xe trên đồng hồ giật lùi", 6_000, out.last { it["k"] == "s" }["w"])
    }

    @Test fun lostStopPositionIsSentAgainWhileGuiding() {
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(s(50) + ("kmh" to 0)); relay.onComplete(false)
        out.clear()
        clock = 2_000; relay.keepAlive(); finish()
        assertEquals(1, out.count { it["kmh"] == 0 })
    }

    @Test fun lostEndOfGuidanceIsSentAgain() {
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(cmd("end")); relay.onComplete(false)
        out.clear()
        relay.offer(s(50)); finish()
        clock = 2_000; relay.keepAlive(); finish()
        assertEquals(1, out.count { it == cmd("end") })
        relay.offer(g(900)); finish(); out.clear()
        relay.reset(); finish()
        assertEquals("dẫn đường mới rồi thì thôi", 0, out.count { it == cmd("end") })
    }

    @Test fun freshPhoneProcessTellsTheWatchThereIsNoGuidance() {
        relay.offer(s(50)); finish()
        clock = 2_000; relay.keepAlive(); finish()
        clock = 4_000; relay.keepAlive(); finish()
        assertEquals("nói đúng một lần", 1, out.count { it["k"] == "c" && it["x"] == "end" })
    }

    @Test fun doesNotHammerAWatchThatIsGone() {
        relay.offer(s(50)); relay.onComplete(false)
        repeat(60) { clock += 2_000; relay.keepAlive(); relay.onComplete(false); relay.onComplete(false) }
        assertEquals("hai phút: vài lần thử lại, rồi theo nhịp 10 giây", true, out.count { it["k"] == "s" } in 12..20)
        assertEquals(true, out.count { it["k"] == "c" } <= 5)
    }

    @Test fun stopIsSentEvenWhenTheLastCallbackNeverComes() {
        relay.offer(s(50))
        relay.offer(cmd("stop"))
        clock = 12_000; relay.keepAlive(); finish()
        assertEquals(1, out.count { it == cmd("stop") })
    }

    @Test fun endOfGuidanceSurvivesALongOutage() {
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(cmd("end"))
        for (t in 1..40) { clock = t * 1_000L; relay.offer(s(t)); if (t % 2 == 0) relay.keepAlive(); repeat(4) { relay.onComplete(false) } }
        out.clear()
        for (t in 41..50) { clock = t * 1_000L; relay.offer(s(t)); if (t % 2 == 0) relay.keepAlive(); finish() }
        assertEquals("đường truyền tốt lại thì phải gửi được", 1, out.count { it == cmd("end") })
    }

    @Test fun newGuidanceAfterALostEndClearsTheOldLine() {
        relay.offer(g(300)); relay.offer(r(1, 0)); finish()
        relay.offer(cmd("end")); relay.onComplete(false)
        relay.offer(g(900)); finish()
        clock = 2_000; relay.keepAlive(); finish()
        assertEquals("đồng hồ phải xoá đường cũ", emptyList<Int>(), out.last { it["k"] == "r" }["q"])
        relay.offer(r(2, 0)); finish(); out.clear()
        relay.reset(); finish()
        assertEquals("có tuyến thật rồi thì thôi", listOf(r(2, 0)), out.filter { it["k"] == "r" })
    }

    @Test fun reportsHowLongEachKindTakes() {
        relay.offer(s(50)); clock = 1_000; relay.onComplete(true)
        relay.offer(b(0, 1, 0)); clock = 3_500; relay.onComplete(true)
        relay.offer(b(0, 1, 1)); clock = 4_000; relay.onComplete(false)
        assertEquals("vị trí 1 lần, trung bình 1.0 giây, lâu nhất 1.0; bản đồ 1 lần, trung bình 2.5 giây, lâu nhất 2.5", relay.times())
        relay.resetTimes()
        assertEquals("", relay.times())
    }

    @Test fun farMapWaitsForTheCloserLayers() {
        relay.offer(s(50)) // đang gửi
        fun far(i: Int) = mapOf<String, Any>("v" to 1, "k" to "b", "l" to 2, "id" to 9, "i" to i, "of" to 1)
        relay.offer(far(0))
        clock = 500
        relay.offer(b(0, 1, 0))
        relay.onComplete(true)
        assertEquals(0, out.last()["l"])
        relay.onComplete(true)
        assertEquals(2, out.last()["l"])
    }

    @Test fun farMapDoesNotYieldForever() {
        relay.offer(s(50))
        relay.offer(mapOf("v" to 1, "k" to "b", "l" to 2, "id" to 9, "i" to 0, "of" to 1))
        clock = 120_000
        relay.offer(b(0, 1, 0)) // lần gửi đầu kẹt quá lâu nên được bỏ, tới lượt bản đồ
        assertEquals(2, out.last()["l"])
    }

    private fun a(p: String) = mapOf<String, Any>("k" to "a", "p" to p)
    private fun alerts() = out.filter { it["k"] == "a" }.map { it["p"] }

    @Test fun eachKindOfAlertWaitsInItsOwnPlace() {
        relay.offer(g(300))
        relay.offer(a("V")); relay.offer(a("K")); relay.offer(a("L")); relay.offer(a("R"))
        repeat(4) { clock += 500; relay.onComplete(true) }
        assertEquals("rẽ trước, rồi camera, rồi tốc độ; báo rẽ mới thay báo rẽ cũ", listOf("R", "K", "V"), alerts())
    }

    @Test fun lostTurnAlertIsSentOnceMoreWhileStillFresh() {
        relay.offer(a("L")); clock = 1_000; relay.onComplete(false); clock = 2_000; relay.onComplete(false)
        relay.keepAlive(); finish()
        assertEquals(listOf("L", "L"), alerts())
    }

    @Test fun lostTurnAlertIsNotRepeatedTooLate() {
        relay.offer(a("L")); clock = 4_500; relay.onComplete(false); finish()
        assertEquals(listOf("L"), alerts())
        relay.offer(a("K")); relay.onComplete(false); finish()
        relay.offer(a("V")); relay.onComplete(false); finish()
        assertEquals("camera và tốc độ thì không gửi lại", listOf("L", "K", "V"), alerts())
    }

    @Test fun reconnectKeepsAFreshAlert() {
        relay.offer(g(300)); relay.offer(a("L"))
        relay.reset(); finish()
        assertEquals(listOf("L"), alerts())
    }

    @Test fun lostGuidanceIsSentAgainWhilePositionKeepsFlowing() {
        relay.offer(g(300)); relay.onComplete(false)
        for (t in 1..6) { clock = t * 1_000L; relay.offer(s(t)); relay.onComplete(true); if (t % 2 == 0) { relay.keepAlive(); relay.onComplete(true) } }
        assertEquals("hỏng một lần thì gửi lại đúng một lần", 2, out.count { it["k"] == "g" })
    }

    /** Bỏ một tin vì quá hạn, tin kế tiếp là [next], rồi trả lời muộn của tin cũ mới tới. */
    private fun lateReply(next: Map<String, Any>) {
        relay.offer(g(300))
        relay.offer(next)
        clock = 11_000; relay.keepAlive()
        assertEquals(next, out.last())
        clock = 11_200; relay.onComplete(true)
    }

    @Test fun lateReplyDoesNotCountForTheNextMessage() {
        for (next in listOf(cmd("stop"), r(1, 0), b(0, 1, 0))) {
            out.clear(); clock = 0
            val relay = Relay(send = { out.add(it) }, now = { clock }, keepAliveMs = 10_000)
            relay.offer(r(9, 9))
            relay.offer(next)
            clock = 11_000; relay.keepAlive()
            assertEquals(next, out.last())
            clock = 11_200; relay.onComplete(true)  // của tin đầu
            clock = 11_700; relay.onComplete(false) // của tin này: hỏng
            repeat(3) { clock += 2_000; relay.keepAlive(); relay.onComplete(true) }
            assertEquals("$next phải được gửi lại", 2, out.count { it == next })
        }
    }

    @Test fun afterALostReplyTheNextMessageIsRepeatedOnlyOnce() {
        lateReply(r(1, 0)) // chỉ có một trả lời, không rõ của tin nào
        var answered = out.size
        for (t in 12..40) {
            clock = t * 1_000L
            relay.offer(s(t)); if (t % 2 == 0) relay.keepAlive()
            if (out.size > answered) { answered++; relay.onComplete(true) }
        }
        assertEquals(2, out.count { it == r(1, 0) })
    }

    @Test fun bothRepliesArrivingClearsTheDoubt() {
        lateReply(r(1, 0))
        clock = 11_700; relay.onComplete(true)
        repeat(5) { clock += 2_000; relay.keepAlive(); relay.onComplete(true) }
        assertEquals(1, out.count { it == r(1, 0) })
    }

    @Test fun alertDoesNotWaitForTheDoubtToClear() {
        lateReply(r(1, 0))
        relay.offer(a("L"))
        assertEquals(a("L"), out.last())
    }

    @Test fun onlyLatestGuidanceAfterALongOutage() {
        relay.offer(g(300)); relay.onComplete(false)
        for (d in 290 downTo 100 step 10) { clock += 1000; relay.offer(g(d)); relay.onComplete(false) }
        relay.reset(); relay.onComplete(true)
        assertEquals(g(100), sentButBlankRoute().last())
    }

    /** Một trả lời lạ rất có thể là của tin đã bỏ: gửi tiếp ngay thì hai tin chồng nhau trên đường truyền chậm. */
    @Test fun doubtfulReplyDoesNotPileUpMessages() {
        lateReply(r(1, 0))
        relay.offer(s(60))
        for (t in 12..20) { clock = t * 1_000L; relay.keepAlive() }
        assertEquals("chưa biết tin trước tới chưa", r(1, 0), out.last())
        clock = 21_500; relay.keepAlive()
        assertEquals("đợi 10 giây rồi thôi", 60, out.last()["lim"])
    }

    @Test fun firstGuidanceWithoutARouteClearsWhateverTheWatchStillDraws() {
        relay.offer(g(300)); finish()
        clock = 2_000; relay.keepAlive(); finish()
        assertEquals("app vừa chạy lại: đồng hồ có thể còn tuyến cũ", listOf(emptyList<Int>()), out.filter { it["k"] == "r" }.map { it["q"] })
        relay.offer(r(5, 0)); finish(); out.clear()
        relay.offer(g(200)); finish()
        clock = 4_000; relay.keepAlive(); finish()
        assertEquals("có tuyến rồi thì không xoá", 0, out.count { it["k"] == "r" })
    }

    private fun turn(p: String, close: Int) = a(p) + ("t" to close)

    @Test fun earlyTurnAlertMayWaitLongerThanACloseOne() {
        for ((close, sent) in listOf(0 to 1, 1 to 0)) {
            out.clear(); clock = 0
            val relay = Relay(send = { out.add(it) }, now = { clock }, keepAliveMs = 10_000)
            relay.offer(g(300)); relay.offer(turn("R", close))
            clock = 9_000; relay.onComplete(true)
            assertEquals("t = $close", sent, alerts().size)
        }
    }

    @Test fun earlyTurnAlertDiesWithItsTurn() {
        relay.offer(g(300)); relay.offer(turn("R", 0))
        relay.offer(g(290))
        relay.offer(g(0) + ("m" to "?")) // đi lệch
        finish()
        assertEquals(emptyList<Any>(), alerts())
        relay.offer(s(50)); relay.offer(turn("R", 0)); relay.offer(cmd("end")); finish()
        assertEquals(emptyList<Any>(), alerts())
        relay.offer(s(51)); relay.offer(turn("O", 0)); relay.offer(g(300) + ("m" to "L")); finish()
        assertEquals("đồng hồ cũ: vòng xuyến gửi bằng mũi tên trái", listOf("O"), alerts())
    }

    /** Trang bản đồ đang đóng: bản đồ vẫn tới, nhưng chỉ dẫn và vị trí được nhiều lượt hơn. */
    @Test fun hiddenMapGetsOneTurnInFour() {
        relay.mapHidden = true
        for (n in 0 until 40) {
            relay.offer(g(1000 - n)); relay.offer(b(0, n / 10, n % 10))
            relay.onComplete(true)
        }
        assertEquals(10, out.count { it["k"] == "b" }, 1)
        relay.mapHidden = false
        out.clear()
        for (n in 40 until 80) {
            relay.offer(g(1000 - n)); relay.offer(b(0, n / 10, n % 10))
            relay.onComplete(true)
        }
        assertEquals(20, out.count { it["k"] == "b" }, 1)
    }

    private fun assertEquals(want: Int, got: Int, by: Int) = assertEquals("$got, cần $want", true, got in want - by..want + by)

    /** App đồng hồ vừa mở: mảnh gần đi trước tuyến dài, rồi mọi thứ về thứ tự cũ. */
    @Test fun nearMapComesFirstAfterAGreeting() {
        relay.offer(s(50))
        for (i in 0..3) relay.offer(r(1, i))
        relay.offer(b(1, 5, 0)); relay.offer(b(0, 4, 0)); relay.offer(b(0, 4, 1))
        relay.hello()
        finish()
        assertEquals(listOf("b0", "b0", "r", "r", "r", "r", "b1"), out.filter { it["k"] in setOf("r", "b") }.map { "${it["k"]}${it["l"] ?: ""}" })
        out.clear()
        relay.offer(s(51)); relay.offer(r(2, 0)); relay.offer(b(0, 6, 0)); finish()
        assertEquals(listOf("s", "r", "b"), out.map { it["k"] })
    }

    @Test fun nearMapThatNeverArrivesDoesNotHoldTheRouteForever() {
        relay.offer(s(50)); relay.offer(r(1, 0)); relay.offer(b(0, 4, 0)); relay.hello()
        for (t in 1..40) { clock = t * 1_000L; if (t % 2 == 0) relay.keepAlive(); relay.offer(b(0, 4 + t, 0)); relay.onComplete(false) }
        assertEquals(true, out.any { it["k"] == "r" })
    }
}
