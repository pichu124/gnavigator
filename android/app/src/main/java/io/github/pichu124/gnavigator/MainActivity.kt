package io.github.pichu124.gnavigator

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/** Khung tối thiểu để CI dựng APK; app thật bắt đầu sau cổng quyết định. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            text = "gnavigator · giao thức v${Protocol.VERSION}"
            textSize = 20f
            setPadding(48, 96, 48, 48)
        })
    }
}
