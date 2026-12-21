package io.github.pichu124.gnavigator.notiflog

/**
 * Chuyển một giá trị trong extras của thông báo thành kiểu ghi được ra JSON.
 * Kiểu lạ (ảnh, PendingIntent, Parcelable…) chỉ ghi tên lớp để biết là có.
 * [nested] đổi Bundle thành Map; tách riêng để phần này chạy được trên JVM.
 */
object Values {
    fun simplify(v: Any?, nested: (Any) -> Map<String, Any?>? = { null }, depth: Int = 0): Any? = when (v) {
        null, is Boolean, is Number -> v
        is CharSequence -> v.toString()
        is Array<*> -> if (depth > 3) "<array>" else v.map { simplify(it, nested, depth + 1) }
        is List<*> -> if (depth > 3) "<list>" else v.map { simplify(it, nested, depth + 1) }
        is IntArray, is LongArray, is FloatArray, is DoubleArray, is BooleanArray -> v
        else -> {
            val map = if (depth > 3) null else nested(v)
            map?.mapValues { simplify(it.value, nested, depth + 1) } ?: "<${v.javaClass.name}>"
        }
    }
}
