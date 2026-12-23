package io.github.pichu124.gnavigator.route

/** Nhà, Cơ quan và các nơi vừa đi. Chỉ là dữ liệu; cất ở đâu do bên gọi quyết định. */
class SavedPlaces(var home: Place? = null, var work: Place? = null, recent: List<Place> = emptyList()) {
    private val list = recent.toMutableList()
    val recent: List<Place> get() = list

    /** Đưa nơi vừa chọn lên đầu; nơi đã có (cách dưới 100 m) thì không ghi hai lần. */
    fun visited(p: Place) {
        if (near(p, home) || near(p, work)) return
        list.removeAll { near(it, p) }
        list.add(0, p)
        while (list.size > MAX_RECENT) list.removeAt(list.lastIndex)
    }

    fun forget(p: Place) { list.remove(p) }

    fun write(): String = buildString {
        home?.let { appendLine(line("home", it)) }
        work?.let { appendLine(line("work", it)) }
        list.forEach { appendLine(line("recent", it)) }
    }

    private fun line(kind: String, p: Place) = "$kind\t${p.lat}\t${p.lon}\t${p.name.replace(Regex("[\\t\\r\\n]+"), " ")}"

    private fun near(a: Place, b: Place?) = b != null && a.distanceTo(b.lat, b.lon) < 100

    companion object {
        const val MAX_RECENT = 10

        fun read(text: String): SavedPlaces {
            val out = SavedPlaces()
            for (row in text.lines()) {
                val f = row.split('\t', limit = 4)
                if (f.size < 4) continue
                val p = Place(f[3], f[1].toDoubleOrNull() ?: continue, f[2].toDoubleOrNull() ?: continue, 0.0, false)
                when (f[0]) {
                    "home" -> out.home = p
                    "work" -> out.work = p
                    "recent" -> out.list.add(p)
                }
            }
            return out
        }
    }
}
