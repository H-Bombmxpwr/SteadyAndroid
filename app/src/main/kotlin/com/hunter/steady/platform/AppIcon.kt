package com.hunter.steady.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.hunter.steady.R

/**
 * The launcher icon. Each is an alias of the one activity with its own artwork, and only the chosen one is enabled. The
 * default keeps the name `.MainActivity`, so icons already on a home screen survive the update.
 */
enum class AppIcon(val raw: String, val label: String, val art: Int, private val alias: String) {
    SUNSET_DARK("", "Sunset, dark", R.drawable.icon_sunset_dark, "MainActivity"), OCEAN_DARK("Icon-Ocean-Dark", "Ocean, dark", R.drawable.icon_ocean_dark, "IconOceanDark"),
    EMERALD_DARK("Icon-Emerald-Dark", "Emerald, dark", R.drawable.icon_emerald_dark, "IconEmeraldDark"), VIOLET_DARK("Icon-Violet-Dark", "Violet, dark", R.drawable.icon_violet_dark, "IconVioletDark"),
    ROSE_DARK("Icon-Rose-Dark", "Rose, dark", R.drawable.icon_rose_dark, "IconRoseDark"),
    SUNSET_LIGHT("Icon-Sunset-Light", "Sunset, light", R.drawable.icon_sunset_light, "IconSunsetLight"), OCEAN_LIGHT("Icon-Ocean-Light", "Ocean, light", R.drawable.icon_ocean_light, "IconOceanLight"),
    EMERALD_LIGHT("Icon-Emerald-Light", "Emerald, light", R.drawable.icon_emerald_light, "IconEmeraldLight"), VIOLET_LIGHT("Icon-Violet-Light", "Violet, light", R.drawable.icon_violet_light, "IconVioletLight"),
    ROSE_LIGHT("Icon-Rose-Light", "Rose, light", R.drawable.icon_rose_light, "IconRoseLight");

    companion object {
        fun from(raw: String) = entries.firstOrNull { it.raw == raw } ?: SUNSET_DARK

        fun apply(ctx: Context, icon: AppIcon) {
            val pm = ctx.packageManager
            fun set(i: AppIcon, on: Boolean) = pm.setComponentEnabledSetting(ComponentName(ctx.packageName, "com.hunter.steady.${i.alias}"),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            // The new one first, so there's never a moment without any.
            set(icon, true); entries.filter { it != icon }.forEach { set(it, false) }
        }
    }
}
