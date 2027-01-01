package io.github.pichu124.gnavigator.link

/** Trạng thái đang hiện, dựng từ chính các thông điệp gửi sang đồng hồ, để hai màn hình luôn giống nhau. */
class Hud {
    var maneuver = "?"; private set
    var stepM = -1; private set
    /** Vòng xuyến: hướng ra so với hướng vào (độ, dương là bên phải); null khi không rõ. */
    var outDeg: Int? = null; private set
    var road = ""; private set
    var etaMin = -1; private set
    var remainM = -1; private set
    var guiding = false; private set
    var driving = false; private set
    var limit = 0; private set
    var confirmed = false; private set
    var over = false; private set
    var cameraM = -1; private set
    var maybeCameraM = -1; private set
    /** Thứ ở [maybeCameraM] là chỗ hay phạt tốc độ, không phải camera. */
    var isSpot = false; private set
    var speedKmh = -1; private set
    var hereRoad = ""; private set

    @Synchronized
    fun apply(msg: Map<String, Any>) {
        when (msg["k"]) {
            "g" -> {
                guiding = true
                maneuver = msg["m"] as? String ?: "?"
                stepM = msg["d"] as? Int ?: -1
                outDeg = msg["ra"] as? Int
                road = msg["n"] as? String ?: ""
                etaMin = msg["e"] as? Int ?: -1
                remainM = msg["rm"] as? Int ?: -1
            }
            "s" -> {
                driving = true
                limit = msg["lim"] as? Int ?: 0
                confirmed = (msg["c"] as? Int ?: 0) >= 2
                over = msg["o"] as? Boolean ?: false
                cameraM = msg["cam"] as? Int ?: -1
                maybeCameraM = msg["cu"] as? Int ?: -1
                isSpot = msg["cs"] == true
                speedKmh = msg["kmh"] as? Int ?: -1
                hereRoad = msg["rn"] as? String ?: ""
            }
            "c" -> if (msg["x"] == "end") guiding = false else {
                driving = false
                limit = 0
                over = false
                cameraM = -1
                maybeCameraM = -1
                isSpot = false
                speedKmh = -1
                hereRoad = ""
            }
        }
    }
}
