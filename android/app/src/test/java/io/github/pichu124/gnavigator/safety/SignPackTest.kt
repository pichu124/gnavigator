package io.github.pichu124.gnavigator.safety

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SignPackTest {
    private val north = TestWay("Đường Bắc", 0, 0, 0, 0.0 to 0.0, 0.0 to 2000.0)

    private fun sign(kind: SignKind, y: Double, travel: Double, x: Double = 5.0, kmh: Int = 0) =
        RoadSign(TestRoads.lat(y), TestRoads.lon(x), kind, kmh, travel, false)

    private fun pack(vararg s: RoadSign, cams: List<Pair<Double, Double>> = emptyList()) = SignPack("thử", s.toList(), cams)

    private fun engine(d: RoadData, v: Vehicle = Vehicle.CAR, y: Double = 100.0) = SafetyEngine(d, v) {}.also {
        it.onFix(Fix(TestRoads.lat(y), TestRoads.lon(0.0), 1000, 10.0, 0.0, 5.0))
    }

    private val SafetyEngine.sign get() = signs.firstOrNull()?.sign
    private val SafetyEngine.signM get() = signs.firstOrNull()?.m ?: -1
    private fun kinds(e: SafetyEngine) = e.signs.map { it.sign.kind }

    private fun bytes(kinds: List<Int>, cameras: Int = 1, flags: Int = 1): ByteArray {
        val out = ByteArrayOutputStream()
        val o = DataOutputStream(out)
        val note = "nguồn".toByteArray()
        o.writeBytes("GNSG"); o.writeShort(1); o.writeShort(note.size); o.write(note)
        o.writeInt(kinds.size)
        for (k in kinds) { o.writeInt(21_000_000); o.writeInt(105_800_000); o.writeByte(k); o.writeByte(120); o.writeShort(359); o.writeByte(flags) }
        o.writeInt(cameras)
        repeat(cameras) { o.writeInt(21_100_000); o.writeInt(105_900_000) }
        return out.toByteArray()
    }

    @Test fun `đọc đúng tệp do goi_py ghi`() {
        val p = SignPack.parse(bytes(listOf(1, 25)))
        assertEquals("nguồn", p.note)
        assertEquals(listOf(SignKind.SPEED, SignKind.CAR_NO_LEFT_U), p.signs.map { it.kind })
        assertEquals(120, p.signs[0].kmh)
        assertEquals(359.0, p.signs[0].travel, 0.0)
        assertTrue(p.signs[0].conditional)
        assertEquals(listOf(21.1 to 105.9), p.cameras)
    }

    @Test fun `biển STOP đầu ngõ không vẽ lên bản đồ, STOP của đường đang đi thì có`() {
        val stop = listOf(SignKind.STOP.ordinal + 1)
        assertTrue(SignPack.parse(bytes(stop, flags = 0)).signs[0].onMap)
        val side = SignPack.parse(bytes(stop, flags = 2)).signs[0]
        assertTrue(side.hidden && !side.onMap && !side.conditional)
    }

    private fun limited(kmh: Int, forward: Boolean = true, points: Int = 0): Pair<RoadData, SignLimit> {
        val d = TestRoads.data(listOf(north))
        val a = d.firstPoint(0)
        val b = d.lastPoint(0)
        val n = if (points == 0) b - a + 1 else points
        return d to SignLimit(d.latE6[a], d.lonE6[a], d.latE6[b], d.lonE6[b], n, if (forward) kmh else 0, if (forward) 0 else kmh)
    }

    @Test fun `giới hạn theo cặp biển chỉ đổi đúng đường, đúng chiều, gỡ gói thì hết`() {
        val (d, l) = limited(60)
        d.use(SignPack("thử", emptyList(), emptyList(), listOf(l)))
        assertEquals(Limit(60, 2), d.limit(0, Vehicle.CAR, true))
        assertEquals(Limit(60, 2), d.limit(0, Vehicle.MOTORCYCLE, true))
        assertEquals(Limit.UNKNOWN, d.limit(0, Vehicle.CAR, false))
        assertEquals(1, d.signLimitCount)
        d.use(null)
        assertEquals(Limit.UNKNOWN, d.limit(0, Vehicle.CAR, true))
    }

    @Test fun `biển trên 70 không áp cho xe máy`() {
        val (d, l) = limited(80)
        d.use(SignPack("thử", emptyList(), emptyList(), listOf(l)))
        assertEquals(80, d.limit(0, Vehicle.CAR, true).kmh)
        assertEquals(Limit.UNKNOWN, d.limit(0, Vehicle.MOTORCYCLE, true))
    }

    @Test fun `bản đồ đã đổi đường đó thì bỏ qua số`() {
        val (d, l) = limited(60, points = 99)
        d.use(SignPack("thử", emptyList(), emptyList(), listOf(l)))
        assertEquals(Limit.UNKNOWN, d.limit(0, Vehicle.CAR, true))
    }

    @Test fun `đọc phần giới hạn tốc độ của gói`() {
        val more = java.nio.ByteBuffer.allocate(24).putInt(1).putInt(1).putInt(2).putInt(3).putInt(4).putShort(5).put(60).put(0).array()
        val l = SignPack.parse(bytes(listOf(1)) + more).limits.single()
        assertEquals(listOf(1, 2, 3, 4, 5, 60, 0), listOf(l.firstLatE6, l.firstLonE6, l.lastLatE6, l.lastLonE6, l.points, l.forward, l.backward))
        assertThrows(IllegalArgumentException::class.java) { SignPack.parse(bytes(listOf(1)) + more.copyOf(20)) }
    }

    @Test fun `loại biển app chưa biết thì bỏ qua, phần sau vẫn đọc đúng`() {
        val p = SignPack.parse(bytes(listOf(200, 1)))
        assertEquals(1, p.signs.size)
        assertEquals(1, p.cameras.size)
    }

    @Test fun `tệp khác hoặc bị cắt thì báo lỗi`() {
        assertThrows(IllegalArgumentException::class.java) { SignPack.parse("SQLite format 3".toByteArray()) }
        val whole = bytes(listOf(1, 2))
        for (n in 0 until whole.size) assertThrows(IllegalArgumentException::class.java) { SignPack.parse(whole.copyOf(n)) }
    }

    @Test fun `báo biển gần nhất phía trước, đúng chiều`() {
        val d = TestRoads.data(listOf(north))
        d.use(pack(sign(SignKind.BUMP, 300.0, 0.0), sign(SignKind.SPEED, 200.0, 180.0, kmh = 40), sign(SignKind.BEND, 50.0, 0.0), sign(SignKind.BEND, 330.0, 0.0)))
        val e = engine(d)
        assertEquals(SignKind.BUMP, e.sign?.kind)
        assertEquals((200.0).roundToInt().toDouble(), e.signM.toDouble(), 2.0)
    }

    @Test fun `biển ở xa hoặc ở đường bên cạnh thì thôi`() {
        val d = TestRoads.data(listOf(north))
        d.use(pack(sign(SignKind.BUMP, 900.0, 0.0), sign(SignKind.BUMP, 200.0, 0.0, x = 40.0)))
        assertNull(engine(d).sign)
        assertEquals(-1, engine(d).signM)
    }

    @Test fun `biển chỉ cấm ô tô thì không báo cho xe máy`() {
        val d = TestRoads.data(listOf(north))
        d.use(pack(sign(SignKind.CAR_NO_LEFT, 200.0, 0.0)))
        assertNull(engine(d, Vehicle.MOTORCYCLE).sign)
        assertEquals(SignKind.CAR_NO_LEFT, engine(d, Vehicle.CAR).sign?.kind)
    }

    @Test fun `đường dành cho ô tô chỉ báo khi đi xe máy`() {
        val d = TestRoads.data(listOf(north))
        d.use(pack(sign(SignKind.MOTOR_ROAD, 200.0, 0.0)))
        assertEquals(SignKind.MOTOR_ROAD, engine(d, Vehicle.MOTORCYCLE).sign?.kind)
        assertNull(engine(d, Vehicle.CAR).sign)
    }

    @Test fun `mã loại trùng với công cụ dựng gói`() {
        val py = listOf("tools", "../tools", "../../tools").map { File(it, "gnavtools/goi.py") }.first { it.exists() }.readText()
        val names = Regex("\"([a-z_]+)\"").findAll(py.substringAfter("KINDS = {").substringBefore("])}")).map { it.groupValues[1] }.toList()
        assertEquals(SignKind.entries.size, names.size)
        for ((name, kind) in listOf("no_left_or_u_turn_car" to SignKind.CAR_NO_LEFT_U, "give_way" to SignKind.GIVE_WAY, "no_motorcycle" to SignKind.NO_MOTORCYCLE, "dead_end" to SignKind.DEAD_END, "two_way_crossing" to SignKind.TWO_WAY_CROSS))
            assertEquals(kind.ordinal, names.indexOf(name))
    }

    @Test fun `biển tốc độ không đổi giới hạn của đường`() {
        val d = TestRoads.data(listOf(north))
        d.use(pack(sign(SignKind.SPEED, 200.0, 0.0, kmh = 40)))
        assertEquals(0, engine(d).limit.kmh)
    }

    @Test fun `camera của gói là chưa chắc và nhường camera sẵn có`() {
        val d = TestRoads.data(listOf(north), listOf(Triple(0.0, 600.0, 0)))
        d.use(pack(cams = listOf(TestRoads.lat(630.0) to TestRoads.lon(0.0), TestRoads.lat(300.0) to TestRoads.lon(0.0))))
        assertEquals(2, d.cameras.size)
        assertFalse(d.cameras[1].sure)
        assertFalse(d.cameras[1].isSpeed)
        assertEquals(listOf(0, 1), d.cameras.map { it.id })
        assertEquals(200.0, engine(d, y = 100.0).let { if (it.cameraM >= 0) -1.0 else it.maybeCameraM.toDouble() }, 2.0)
    }

    @Test fun `hiện hai biển sắp tới, gần trước`() {
        val d = TestRoads.data(listOf(north))
        d.use(pack(sign(SignKind.BEND, 215.0, 0.0), sign(SignKind.BUMP, 200.0, 0.0), sign(SignKind.NARROWS, 230.0, 0.0)))
        assertEquals(listOf(SignKind.BUMP, SignKind.BEND), kinds(engine(d)))
    }

    @Test fun `hai biển cùng loại gần nhau là một, xa nhau hoặc khác số là hai`() {
        val d = TestRoads.data(listOf(north))
        d.use(pack(sign(SignKind.BUMP, 200.0, 0.0), sign(SignKind.BUMP, 230.0, 0.0, x = -5.0)))
        assertEquals(1, engine(d).signs.size)
        d.use(pack(sign(SignKind.BUMP, 150.0, 0.0), sign(SignKind.BUMP, 300.0, 0.0)))
        assertEquals(2, engine(d).signs.size)
        d.use(pack(sign(SignKind.SPEED, 200.0, 0.0, kmh = 60), sign(SignKind.SPEED, 210.0, 0.0, kmh = 80)))
        assertEquals(2, engine(d).signs.size)
    }

    @Test fun `đi qua biển đầu thì biển cùng loại ngay sau không hiện lại`() {
        val d = TestRoads.data(listOf(north))
        d.use(pack(sign(SignKind.BUMP, 200.0, 0.0), sign(SignKind.BUMP, 230.0, 0.0, x = -5.0), sign(SignKind.BUMP, 500.0, 0.0)))
        val e = SafetyEngine(d, Vehicle.CAR) {}
        val seen = ArrayList<Double>()
        for (y in 100..520 step 10) {
            e.onFix(Fix(TestRoads.lat(y.toDouble()), TestRoads.lon(0.0), y * 100L, 10.0, 0.0, 5.0))
            e.sign?.let { if (seen.lastOrNull() != it.lat) seen.add(it.lat) }
        }
        assertEquals(listOf(TestRoads.lat(200.0), TestRoads.lat(500.0)), seen)
    }

    @Test fun `biển sát đường song song cùng chiều thì không phải của mình`() {
        val beside = TestWay("Đường gom", 1, 0, 0, 20.0 to 0.0, 20.0 to 2000.0)
        val d = TestRoads.data(listOf(north, beside))
        d.use(pack(sign(SignKind.BUMP, 200.0, 0.0, x = 18.0)))
        assertNull(engine(d).sign)
        d.use(pack(sign(SignKind.BUMP, 200.0, 0.0, x = 9.0)))
        assertEquals(SignKind.BUMP, engine(d).sign?.kind)
        // Đường bên cạnh đi ngược chiều thì biển vẫn là của mình.
        val opposite = TestWay("Đường Bắc", 1, 0, 0, 20.0 to 2000.0, 20.0 to 0.0)
        val o = TestRoads.data(listOf(north, opposite))
        o.use(pack(sign(SignKind.BUMP, 200.0, 0.0, x = 18.0)))
        assertEquals(SignKind.BUMP, engine(o).sign?.kind)
    }

    @Test fun `theo tuyến thì chỉ báo cấm rẽ khi tuyến rẽ đúng hướng đó`() {
        val left = TestWay("Đường Tây", 0, 0, 0, 0.0 to 300.0, -500.0 to 300.0)
        val d = TestRoads.data(listOf(TestWay("Đường Bắc", 0, 0, 0, 0.0 to 0.0, 0.0 to 300.0, 0.0 to 2000.0), left))
        fun follow(ways: List<Int>, vararg p: Pair<Double, Double>): SafetyEngine {
            val at = DoubleArray(p.size)
            for (i in 1 until p.size) at[i] = at[i - 1] + Geo.hypot(p[i].first - p[i - 1].first, p[i].second - p[i - 1].second)
            return SafetyEngine(d, Vehicle.CAR) {}.also {
                it.planned = Planned(DoubleArray(p.size) { i -> TestRoads.lat(p[i].second) }, DoubleArray(p.size) { i -> TestRoads.lon(p[i].first) }, ways.toIntArray(), at, 100.0, true)
                it.onFix(Fix(TestRoads.lat(100.0), TestRoads.lon(0.0), 1000, 10.0, 0.0, 5.0))
            }
        }
        d.use(pack(sign(SignKind.NO_LEFT, 285.0, 0.0), sign(SignKind.NO_RIGHT, 286.0, 0.0), sign(SignKind.NO_U, 287.0, 0.0), sign(SignKind.ONLY_STRAIGHT, 288.0, 0.0)))
        assertEquals(listOf(SignKind.ONLY_STRAIGHT), kinds(follow(listOf(0, 0), 0.0 to 0.0, 0.0 to 300.0, 0.0 to 2000.0)))
        assertEquals(listOf(SignKind.NO_LEFT, SignKind.ONLY_STRAIGHT), kinds(follow(listOf(0, 1), 0.0 to 0.0, 0.0 to 300.0, -500.0 to 300.0)))
        assertEquals(listOf(SignKind.NO_LEFT, SignKind.NO_RIGHT), kinds(engine(d))) // không có tuyến thì báo hết
    }

    @Test fun `gỡ gói thì về như cũ`() {
        val d = TestRoads.data(listOf(north), listOf(Triple(0.0, 600.0, 0)))
        d.use(pack(sign(SignKind.BUMP, 200.0, 0.0), cams = listOf(TestRoads.lat(300.0) to TestRoads.lon(0.0))))
        d.use(null)
        assertEquals(1, d.cameras.size)
        assertNull(engine(d).sign)
    }
}
