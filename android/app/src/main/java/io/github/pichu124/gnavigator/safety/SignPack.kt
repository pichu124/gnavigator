package io.github.pichu124.gnavigator.safety

import java.nio.ByteBuffer

/** Loại biển app biết báo; [only]: chỉ báo cho loại xe đó. Thứ tự trùng với KINDS trong tools/gnavtools/goi.py: mã = vị trí + 1, chỉ thêm vào cuối. */
enum class SignKind(val label: String, val shape: Shape, val only: Vehicle? = null) {
    SPEED("Giới hạn tốc độ", Shape.SPEED),
    BEND("Chỗ ngoặt nguy hiểm", Shape.DANGER),
    BUMP("Gờ giảm tốc", Shape.DANGER),
    NARROWS("Đường hẹp lại", Shape.DANGER),
    CHILDREN("Trẻ em", Shape.DANGER),
    RAILWAY("Giao đường sắt", Shape.DANGER),
    ROADWORKS("Công trường", Shape.DANGER),
    STOP("Dừng lại", Shape.STOP),
    SLOW("Đi chậm", Shape.DANGER),
    ROCKS("Đá lở", Shape.DANGER),
    HILL("Dốc", Shape.DANGER),
    SLIPPERY("Đường trơn", Shape.DANGER),
    NO_OVERTAKING("Cấm vượt", Shape.BAN),
    DANGER("Nguy hiểm", Shape.DANGER),
    NO_LEFT("Cấm rẽ trái", Shape.BAN),
    NO_RIGHT("Cấm rẽ phải", Shape.BAN),
    NO_U("Cấm quay đầu", Shape.BAN),
    NO_LEFT_U("Cấm rẽ trái, quay đầu", Shape.BAN),
    NO_RIGHT_U("Cấm rẽ phải, quay đầu", Shape.BAN),
    NO_LEFT_RIGHT("Cấm rẽ trái, rẽ phải", Shape.BAN),
    NO_STRAIGHT("Cấm đi thẳng", Shape.BAN),
    CAR_NO_LEFT("Cấm ô tô rẽ trái", Shape.BAN, only = Vehicle.CAR),
    CAR_NO_RIGHT("Cấm ô tô rẽ phải", Shape.BAN, only = Vehicle.CAR),
    CAR_NO_U("Cấm ô tô quay đầu", Shape.BAN, only = Vehicle.CAR),
    CAR_NO_LEFT_U("Cấm ô tô rẽ trái, quay đầu", Shape.BAN, only = Vehicle.CAR),
    URBAN("Khu đông dân cư", Shape.INFO),
    URBAN_END("Hết khu đông dân cư", Shape.END),
    SPEED_END("Hết giới hạn tốc độ", Shape.END),
    ALL_END("Hết mọi lệnh cấm", Shape.END),
    OVERTAKING_END("Hết cấm vượt", Shape.END),
    CAMERA_SIGN("Biển báo có camera phạt", Shape.INFO),
    LIGHT("Sắp tới đèn giao thông", Shape.DANGER),
    ROUNDABOUT("Sắp tới vòng xuyến", Shape.DANGER),
    GIVE_WAY("Nhường đường", Shape.GIVE_WAY),
    GIVE_ONCOMING("Nhường xe ngược chiều", Shape.BAN),
    TUNNEL("Hầm", Shape.DANGER),
    CLIFF("Bờ sông, bờ vực", Shape.DANGER),
    TWO_WAY("Đường hai chiều", Shape.DANGER),
    WINDING("Hai chiều hoặc ngoặt liên tiếp", Shape.DANGER),
    DUAL("Đường đôi", Shape.DANGER),
    ANIMALS("Gia súc", Shape.DANGER),
    CYCLISTS("Người đi xe đạp", Shape.DANGER),
    ONLY_LEFT("Chỉ được rẽ trái", Shape.ORDER),
    ONLY_RIGHT("Chỉ được rẽ phải", Shape.ORDER),
    ONLY_STRAIGHT("Chỉ được đi thẳng", Shape.ORDER),
    ONLY_LEFT_RIGHT("Chỉ được rẽ trái hoặc phải", Shape.ORDER),
    ONLY_STRAIGHT_LEFT("Chỉ đi thẳng hoặc rẽ trái", Shape.ORDER),
    ONLY_STRAIGHT_RIGHT("Chỉ đi thẳng hoặc rẽ phải", Shape.ORDER),
    NO_STRAIGHT_TURN("Cấm đi thẳng và rẽ", Shape.BAN),
    MOTOR_ROAD("Đường, làn dành cho ô tô", Shape.INFO, only = Vehicle.MOTORCYCLE),
    NO_MOTORCYCLE("Cấm xe máy", Shape.BAN, only = Vehicle.MOTORCYCLE),
    NO_CAR_MOTORCYCLE("Cấm ô tô và xe máy", Shape.BAN),
    DEAD_END("Có đường cụt", Shape.INFO),
    ACCIDENTS("Đoạn hay xảy ra tai nạn", Shape.DANGER),
    ROLLOVER("Đoạn xe dễ bị lật", Shape.DANGER),
    TWO_WAY_CROSS("Giao với đường hai chiều", Shape.DANGER);

    /**
     * Có vẽ trên bản đồ không. Biển cấm rẽ phủ kín các nút lớn, biển nguy hiểm trùng hình với chỗ hay phạt tốc độ:
     * hai nhóm đó chỉ báo khi sắp tới, kèm tên.
     */
    val onMap get() = shape == Shape.SPEED || shape == Shape.STOP

    /** Các hướng rẽ bị cấm, nếu là biển cấm rẽ: L trái, R phải, U quay đầu. */
    val bans: String get() = when (this) {
        NO_LEFT, CAR_NO_LEFT -> "L"
        NO_RIGHT, CAR_NO_RIGHT -> "R"
        NO_U, CAR_NO_U -> "U"
        NO_LEFT_U, CAR_NO_LEFT_U -> "LU"
        NO_RIGHT_U -> "RU"
        NO_LEFT_RIGHT -> "LR"
        else -> ""
    }

    enum class Shape { SPEED, DANGER, STOP, BAN, GIVE_WAY, ORDER, INFO, END }
}

/** [travel]: chiều xe đi mà biển nhắm tới (độ, 0 = bắc). [conditional]: có biển phụ (giờ, loại xe) mà app không đọc được.
 * [hidden]: không vẽ trên bản đồ, vì là biển đầu ngõ (chỉ của xe từ ngõ ra) hoặc chỗ đó đã vẽ một biển y hệt; vẫn báo khi sắp tới. */
class RoadSign(val lat: Double, val lon: Double, val kind: SignKind, val kmh: Int, val travel: Double, val conditional: Boolean,
               val hidden: Boolean = false) {
    val onMap get() = kind.onMap && !hidden
    fun appliesTo(v: Vehicle) = kind.only == null || kind.only == v
    fun sameAs(o: RoadSign) = kind == o.kind && kmh == o.kmh
    fun metersTo(o: RoadSign) = Geo.offset(lat, lon, o.lat, o.lon).let { (x, y) -> Geo.hypot(x, y) }
}

/**
 * Giới hạn tốc độ suy từ hai biển cùng số ở hai đầu quãng đường. Nhận ra đường trong roads.bin bằng điểm đầu, điểm cuối
 * và số điểm; bản đồ đổi đường đó thì không khớp nữa và số bị bỏ qua. [forward], [backward]: km/h, 0 là không đổi.
 */
class SignLimit(val firstLatE6: Int, val firstLonE6: Int, val lastLatE6: Int, val lastLonE6: Int, val points: Int, val forward: Int, val backward: Int)

/**
 * Gói biển báo và camera người dùng tự nạp từ tệp (định dạng: tools/gnavtools/goi.py). Không có trong APK vì app
 * phát hành công khai mà gói chỉ để dùng riêng.
 */
class SignPack(val note: String, val signs: List<RoadSign>, val cameras: List<Pair<Double, Double>>,
               val limits: List<SignLimit> = emptyList()) {
    companion object {
        const val MAGIC = "GNSG"
        private const val VERSION = 1
        private const val SIGN_BYTES = 13
        private const val CAMERA_BYTES = 8
        private const val LIMIT_BYTES = 20

        fun parse(bytes: ByteArray): SignPack {
            require(bytes.size >= 8 && String(bytes, 0, 4, Charsets.US_ASCII) == MAGIC) { "không phải gói biển báo" }
            val b = ByteBuffer.wrap(bytes, 4, bytes.size - 4)
            val version = b.short.toInt()
            require(version == VERSION) { "gói phiên bản $version, app cần $VERSION" }
            val size = b.short.toInt() and 0xFFFF
            require(size <= b.remaining()) { "tệp bị cắt" }
            val note = String(ByteArray(size).also { b.get(it) }, Charsets.UTF_8)
            fun count(each: Int): Int {
                require(b.remaining() >= 4) { "tệp bị cắt" }
                return b.int.also { require(it in 0..b.remaining() / each) { "tệp bị cắt" } }
            }
            val signs = ArrayList<RoadSign>()
            repeat(count(SIGN_BYTES)) {
                val lat = b.int / 1e6
                val lon = b.int / 1e6
                val kind = SignKind.entries.getOrNull((b.get().toInt() and 0xFF) - 1)
                val kmh = b.get().toInt() and 0xFF
                val travel = (b.short.toInt() and 0xFFFF).toDouble()
                val flags = b.get().toInt()
                if (kind != null) signs.add(RoadSign(lat, lon, kind, kmh, travel, flags and 1 != 0, flags and 2 != 0)) // gói mới có loại app chưa biết
            }
            val cameras = List(count(CAMERA_BYTES)) { b.int / 1e6 to b.int / 1e6 }
            // Gói từ trước 0.8.5 chưa có phần này.
            val limits = if (!b.hasRemaining()) emptyList() else List(count(LIMIT_BYTES)) {
                SignLimit(b.int, b.int, b.int, b.int, b.short.toInt() and 0xFFFF, b.get().toInt() and 0xFF, b.get().toInt() and 0xFF)
            }
            return SignPack(note, signs, cameras, limits)
        }
    }
}
