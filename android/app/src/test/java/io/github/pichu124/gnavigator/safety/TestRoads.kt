package io.github.pichu124.gnavigator.safety

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/** flags như trong roadsdb.py; roadClass 6 là secondary. */
class TestWay(val name: String, val flags: Int, val limit: Int, val conf: Int, vararg val pts: Pair<Double, Double>, val roadClass: Int = 6)

/** Cấm rẽ tại (x, y) từ đường thứ [from] sang đường thứ [to]. */
class TestRule(val from: Int, val x: Double, val y: Double, val to: Int, val only: Boolean = false, val vehicles: Int = 6)

/** Bản đồ thử dựng tay, toạ độ mét quanh một gốc; cùng định dạng với tools/gnavtools/roadsdb.py. */
object TestRoads {
    private const val LAT0 = 21.0
    private const val LON0 = 105.8
    fun lat(y: Double) = LAT0 + y / 111_320
    fun lon(x: Double) = LON0 + x / (111_320 * cos(LAT0 * PI / 180))

    fun data(
        ways: List<TestWay>,
        cams: List<Triple<Double, Double, Int>> = emptyList(),
        rules: List<TestRule> = emptyList(),
        places: List<Triple<String, Double, Double>> = emptyList(),
        /** null: tệp dựng từ trước khi có đèn. */
        lights: List<Pair<Double, Double>>? = null,
    ): RoadData {
        val bytes = ByteArrayOutputStream()
        val o = DataOutputStream(bytes)
        fun str(s: String) = s.toByteArray().let { o.writeShort(it.size); o.write(it) }
        fun e6(v: Double) = (v * 1e6).roundToInt()
        fun at(x: Double, y: Double) { o.writeInt(e6(lat(y))); o.writeInt(e6(lon(x))) }
        o.writeBytes("GNRD"); o.writeShort(2); str("thử")
        o.writeInt(ways.size + places.size + 1); str(""); ways.forEach { str(it.name) }; places.forEach { str(it.first) }
        o.writeInt(ways.size)
        ways.forEachIndexed { i, w ->
            o.writeInt(i + 1); o.writeByte(w.flags); o.writeByte(0); o.writeByte(w.roadClass)
            repeat(4) { o.writeByte(w.limit) }
            repeat(2) { o.writeByte(w.conf) }
            o.writeShort(w.pts.size)
            var pa = 0
            var po = 0
            w.pts.forEachIndexed { k, (x, y) ->
                val a = e6(lat(y))
                val b = e6(lon(x))
                if (k == 0) { o.writeInt(a); o.writeInt(b) } else { o.writeShort(a - pa); o.writeShort(b - po) }
                pa = a; po = b
            }
        }
        o.writeInt(cams.size)
        cams.forEach { (x, y, kind) -> at(x, y); o.writeByte(kind); o.writeInt(0) }
        o.writeInt(rules.size)
        rules.forEach { r -> o.writeInt(r.from); at(r.x, r.y); o.writeInt(r.to); o.writeByte((if (r.only) 1 else 0) or r.vehicles) }
        o.writeInt(0) // vùng nền
        o.writeInt(places.size)
        places.forEachIndexed { i, p -> o.writeInt(ways.size + 1 + i); at(p.second, p.third) }
        lights?.let { l -> o.writeInt(l.size); l.forEach { (x, y) -> at(x, y) } }
        return RoadData.parse(bytes.toByteArray())
    }
}
