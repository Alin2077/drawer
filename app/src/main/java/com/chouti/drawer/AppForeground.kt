package com.chouti.drawer

/** 应用是否在前台：决定「打开 App」能不能直接拉起。 */
object AppForeground {
    @Volatile
    var active: Boolean = false
}
