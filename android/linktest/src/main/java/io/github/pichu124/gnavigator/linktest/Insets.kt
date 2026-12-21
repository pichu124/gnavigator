package io.github.pichu124.gnavigator.linktest

import android.os.Build
import android.view.View
import android.view.WindowInsets

/**
 * Từ Android 15 (targetSdk 35+) app luôn vẽ tràn dưới thanh trạng thái và thanh điều hướng.
 * Thêm khoảng đệm đúng bằng các thanh đó để nút trên cùng không bị che.
 */
object Insets {
    fun <T : View> fit(root: T): T {
        val base = intArrayOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val (l, t, r, b) = if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                listOf(i.left, i.top, i.right, i.bottom)
            } else {
                legacy(insets)
            }
            v.setPadding(base[0] + l, base[1] + t, base[2] + r, base[3] + b)
            insets
        }
        root.requestApplyInsets()
        return root
    }

    @Suppress("DEPRECATION")
    private fun legacy(insets: WindowInsets): List<Int> = listOf(
        insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
        insets.systemWindowInsetRight, insets.systemWindowInsetBottom,
    )
}
