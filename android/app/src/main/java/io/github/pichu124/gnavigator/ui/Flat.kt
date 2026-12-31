package io.github.pichu124.gnavigator.ui

/** Toạ độ phẳng tính bằng mét; càng xa vĩ tuyến 21 càng méo theo chiều ngang, nhiều nhất khoảng 2% ở miền Bắc. Trục y hướng xuống nam, như màn hình. */
object Flat {
    private const val KX = 111_320 * 0.93358 // cos 21 độ
    private const val KY = 111_320.0
    fun x(lon: Double) = (lon - 105.8) * KX
    fun y(lat: Double) = (21.0 - lat) * KY
    fun lon(x: Double) = 105.8 + x / KX
    fun lat(y: Double) = 21.0 - y / KY
}
