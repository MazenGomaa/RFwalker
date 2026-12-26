package com.rfwalker.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/** True while the activity is being recreated (rotation, theme change), false when the screen is really left. */
tailrec fun Context.isChangingConfigurations(): Boolean = when (this) {
    is Activity -> isChangingConfigurations
    is ContextWrapper -> baseContext.isChangingConfigurations()
    else -> false
}
