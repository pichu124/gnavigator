package io.github.pichu124.gnavigator.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.pichu124.gnavigator.R

/**
 * Màu, chữ và nút dùng chung. Lấy từ biển chỉ đường: nền xanh dương, viền trắng, phông Overpass
 * (họ phông biển báo). Đỏ chỉ dùng cho dừng và quá tốc độ, vàng cho camera.
 */
class Kit(private val c: Context, val night: Boolean = isNight(c)) {
    val surface = if (night) Color.rgb(0x16, 0x1E, 0x2B) else Color.WHITE
    val ink = if (night) Color.rgb(0xF2, 0xF5, 0xFA) else Color.rgb(0x12, 0x20, 0x38)
    val muted = if (night) Color.rgb(0xA3, 0xB0, 0xC4) else Color.rgb(0x52, 0x60, 0x78)
    val soft = if (night) Color.rgb(0x27, 0x33, 0x46) else Color.rgb(0xE6, 0xED, 0xF7)
    val link = if (night) Color.rgb(0x9C, 0xC2, 0xF7) else SIGN

    private val density = c.resources.displayMetrics.density
    fun px(dp: Int) = (dp * density + 0.5f).toInt()

    fun plate(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = radius * density }

    fun touch(color: Int, radius: Int) =
        RippleDrawable(ColorStateList.valueOf(if (night) 0x33FFFFFF else 0x22000000), plate(color, radius), plate(Color.WHITE, radius))

    fun text(s: String, size: Float, color: Int = ink, strong: Boolean = false) = TextView(c).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        typeface = if (strong) bold(c) else regular(c)
    }

    fun icon(res: Int, color: Int = ink, size: Int = 24) = ImageView(c).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

    /** Nút có chữ, kèm biểu tượng nếu có. Cao tối thiểu 52 dp để dễ bấm. */
    fun button(label: String, res: Int? = null, fill: Int = soft, color: Int = ink, onClick: () -> Unit) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = touch(fill, 10)
        minimumHeight = px(52)
        setPadding(px(14), px(6), px(16), px(6))
        res?.let { addView(icon(it, color, 22)) }
        addView(text(label, 17f, color, strong = true).apply { gravity = Gravity.CENTER; setPadding(if (res != null) px(8) else 0, 0, 0, 0) })
        setOnClickListener { onClick() }
    }

    fun iconButton(res: Int, label: String, fill: Int = Color.TRANSPARENT, color: Int = ink, size: Int = 52, onClick: () -> Unit) = ImageView(c).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.CENTER
        background = touch(fill, 10)
        contentDescription = label
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
        setOnClickListener { onClick() }
    }

    /** Hai lựa chọn cạnh nhau, cái đang chọn tô xanh. */
    fun choice(options: List<Pair<Int, String>>, selected: Int, onPick: (Int) -> Unit) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        background = plate(soft, 10)
        options.forEachIndexed { i, (res, label) ->
            val on = i == selected
            addView(button(label, res, if (on) SIGN else Color.TRANSPARENT, if (on) Color.WHITE else ink) { if (!on) onPick(i) }.apply {
                minimumHeight = px(48)
                isSelected = on
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** Vài thẻ cạnh nhau, chọn một; mỗi thẻ có dòng chính và dòng phụ. */
    fun cards(options: List<Pair<String, String>>, selected: Int, onPick: (Int) -> Unit) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        options.forEachIndexed { i, (title, sub) ->
            val on = i == selected
            addView(column(
                text(title, 17f, if (on) Color.WHITE else ink, strong = true).apply { maxLines = 1 },
                text(sub, 14f, if (on) Color.WHITE else muted).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END },
            ).apply {
                background = touch(if (on) SIGN else soft, 10)
                setPadding(px(12), px(8), px(8), px(8))
                isSelected = on
                setOnClickListener { if (!on) onPick(i) }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = px(8) })
        }
    }

    fun row(vararg views: View) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { addView(it) }
    }

    fun column(vararg views: View) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it) }
    }

    companion object {
        val SIGN = Color.rgb(0x0B, 0x4D, 0xA2)
        val RED = Color.rgb(0xC9, 0x1F, 0x2B)
        val GREEN = Color.rgb(0x1E, 0x8E, 0x4E)
        val AMBER = Color.rgb(0xE0, 0x8A, 0x00)

        fun isNight(c: Context) = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        fun regular(c: Context): Typeface = c.resources.getFont(R.font.sign)
        fun bold(c: Context): Typeface = c.resources.getFont(R.font.sign_bold)
    }
}
