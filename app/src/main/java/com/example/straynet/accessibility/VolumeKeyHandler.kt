package com.example.straynet.accessibility

import android.view.KeyEvent

class VolumeKeyHandler(
    private val onTripleVolDown: () -> Unit,
    private val onLongVolDown: () -> Unit
) {
    private var pressCount = 0
    private var lastPressTime = 0L
    private var keyDownTime = 0L

    fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.repeatCount == 0) {
                keyDownTime = System.currentTimeMillis()
                val now = System.currentTimeMillis()
                if (now - lastPressTime < 2000L) {
                    pressCount++
                } else {
                    pressCount = 1
                }
                lastPressTime = now

                if (pressCount >= 3) {
                    pressCount = 0
                    onTripleVolDown()
                    return true
                }
            } else {
                val duration = System.currentTimeMillis() - keyDownTime
                if (duration >= 3000L && pressCount > 0) {
                    pressCount = 0
                    onLongVolDown()
                    return true
                }
            }
        }
        return false
    }
}
