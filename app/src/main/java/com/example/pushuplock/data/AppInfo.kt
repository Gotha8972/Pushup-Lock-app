package com.example.pushuplock.data

import android.graphics.drawable.Drawable

data class AppInfo(
    val name: String,
    val packageName: String,
    val icon: Drawable,
    var isBlocked: Boolean = false,
    var isAlwaysAllowed: Boolean = false
)
