package de.kirakodo.weathernow

import android.content.Context

object BuildConfigInfo {
    fun versionName(c: Context): String =
        runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: "?"
}
