package com.nexora.launcher.core

/** X11 keysym values used by the display protocol. */
object Keysyms {
    const val BACKSPACE = 0xFF08
    const val TAB = 0xFF09
    const val RETURN = 0xFF0D
    const val ESCAPE = 0xFF1B
    const val DELETE = 0xFFFF
    const val HOME = 0xFF50
    const val LEFT = 0xFF51
    const val UP = 0xFF52
    const val RIGHT = 0xFF53
    const val DOWN = 0xFF54
    const val PAGE_UP = 0xFF55
    const val PAGE_DOWN = 0xFF56
    const val END = 0xFF57
    const val SHIFT_L = 0xFFE1
    const val CONTROL_L = 0xFFE3
    const val ALT_L = 0xFFE9

    fun fromChar(c: Char): Int = when {
        c == '\n' -> RETURN
        c == '\t' -> TAB
        c.code in 0x20..0x7E || c.code in 0xA0..0xFF -> c.code
        else -> 0x01000000 + c.code // Unicode keysym
    }
}
