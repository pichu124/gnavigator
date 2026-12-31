package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.RoadSign
import io.github.pichu124.gnavigator.safety.SafetyEngine
import io.github.pichu124.gnavigator.safety.SignPack
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos

/**
 * Lái giả các tuyến ngẫu nhiên ở nội thành Hà Nội với gói biển báo thật, đếm mỗi km hiện bao nhiêu biển và có kịp đọc không.
 * Gói không nằm trong repo: đặt đường dẫn vào biến môi trường GNAV_SIGNS, thiếu thì bỏ qua. GNAV_SIGNS_LOG: ghi từng giây
 * ra tệp để tìm chỗ hiện sai.
 */
class RealSignsTest {
    private val roads = File("src/main/assets/roads.bin")
    private val pack = System.getenv("GNAV_SIGNS")?.let(::File)

    @Test fun signsStayReadable() {
        assumeTrue("không có ${roads.path}", roads.exists())
        assumeTrue("không có gói biển báo", pack?.exists() == true)
        val data = RoadData.parse(roads.readBytes())
        data.use(SignPack.parse(pack!!.readBytes()))
        val limits = SignPack.parse(pack.readBytes()).limits.size
        println("SIGNS giới hạn theo biển: gắn được ${data.signLimitCount} trên $limits đường")
        assertTrue("roads.bin đổi quá nhiều, cần dựng lại gói", data.signLimitCount >= limits * 0.9)
        val index = data.signs.withIndex().associate { (i, s) -> s to i }
        val graph = RoadGraph(data)
        val near = data.latE6.indices.filter { data.latE6[it] in 20_950_000..21_100_000 && data.lonE6[it] in 105_740_000..105_900_000 }
        val log = StringBuilder()
        for (v in Vehicle.entries) {
            val r = Random(4)
            val pairs = List(TRIPS) { near[r.nextInt(near.size)] to near[r.nextInt(near.size)] }
            val trips = pairs.parallelStream().map { (a, b) ->
                Router(graph, v).route(data.latE6[a] / 1e6, data.lonE6[a] / 1e6, null, data.latE6[b] / 1e6, data.lonE6[b] / 1e6, "x")
            }.toList().filterNotNull().filter { it.lengthM > 2_000 }
            for (guided in listOf(true, false)) {
                val logs = trips.indices.toList().parallelStream().map { drive(data, trips[it], v, guided, it, index) }.toList()
                val km = trips.sumOf { it.lengthM } / 1000
                val shown = logs.sumOf { it.shown }
                println("SIGNS $v ${if (guided) "có tuyến" else "không tuyến"}: ${trips.size} chuyến ${km.toInt()} km, " +
                    "${"%.1f".format(shown / km)} lần hiện/km, ${"%.0f".format(100.0 * logs.sumOf { it.flashes } / shown)}% dưới 2 giây, " +
                    "có biển ${"%.0f".format(100.0 * logs.sumOf { it.busy } / logs.sumOf { it.seconds })}% thời gian")
                logs.forEach { log.append(it.lines) }
                assertTrue(shown > 0)
                assertTrue("biển hiện rồi mất quá nhanh", logs.sumOf { it.flashes } < shown * 0.15)
            }
        }
        System.getenv("GNAV_SIGNS_LOG")?.let { File(it).writeText(log.toString()) }
    }

    private class Trip(val shown: Int, val flashes: Int, val busy: Int, val seconds: Int, val lines: CharSequence)

    private fun drive(data: RoadData, route: Route, v: Vehicle, guided: Boolean, id: Int, index: Map<RoadSign, Int>): Trip {
        val r = Random(id.toLong())
        val engine = SafetyEngine(data, v) {}
        val guide = RouteGuide(route)
        // Lệch cả chuyến 4 m cộng rung 2 m mỗi giây.
        val bx = r.nextGaussian() * 4
        val by = r.nextGaussian() * 4
        val lines = StringBuilder()
        val since = HashMap<RoadSign, Int>()
        var shown = 0
        var flashes = 0
        var busy = 0
        val fixes = NavSession.simulate(route, 0, 35.0)
        var seg = 0
        fixes.forEachIndexed { t, f ->
            val fix = f.copy(lat = f.lat + (by + r.nextGaussian() * 2) / 111_320, lon = f.lon + (bx + r.nextGaussian() * 2) / (111_320 * cos(f.lat * PI / 180)),
                bearing = (f.bearing!! + r.nextGaussian() * 4 + 360) % 360, accuracyM = 8.0)
            guide.onFix(fix)
            engine.planned = if (guided) guide.planned() else null
            engine.onFix(fix)
            val now = engine.signs.map { it.sign }
            for (s in now) if (since.putIfAbsent(s, t) == null) shown++
            for (s in since.keys - now.toSet()) if (t - since.remove(s)!! < 2) flashes++
            if (now.isNotEmpty()) busy++
            val done = t * 35.0 / 3.6
            while (seg < route.size - 2 && route.metersAt[seg + 1] <= done) seg++
            lines.append("$v\t$guided\t$id\t$t\t${"%.6f".format(f.lat)}\t${"%.6f".format(f.lon)}\t${f.bearing!!.toInt()}\t${data.name(route.segmentWay[seg])}\t${engine.signs.joinToString(",") { "${index[it.sign]}:${it.m}" }}\n")
        }
        return Trip(shown, flashes, busy, fixes.size, lines)
    }

    private companion object {
        const val TRIPS = 100
    }
}
