package com.quicksearch.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object Constants {
    val COMPATIBILITY_QUICK_SEARCH = Compatibility(
        name = "Quick Search",
        packageName = "com.tk.quicksearch",
        apkFileType = ApkFileType.APK,
        appIconColor = 0x1A73E8,
        targets = listOf(
            AppTarget(
                version = null,
            ),
            AppTarget(
                version = "5.6",
            ),
        ),
    )
}
