package com.cryothink.musify.ui

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Helpers for keeping playback and syncing alive on phones with aggressive battery savers.
 *
 * Every phone gets the standard Android "battery optimization" exemption. On top of that, many
 * brands have their own background killer with a separate switch (Autostart, App launch, Background
 * activity...). [oem] describes that screen for the current phone, if it's one we know.
 */
object BackgroundPermissions {

    /** A brand's own background-activity screen. */
    class Oem(
        /** Settings row title, e.g. "Autostart (MIUI)". */
        val title: String,
        /** What to turn on there. */
        val hint: String,
        /** dontkillmyapp.com page with step-by-step help for this brand. */
        val guideSlug: String,
        /** Screens to try, best first. Brands move these around between versions. */
        val screens: List<ComponentName>,
    )

    private fun c(pkg: String, cls: String) = ComponentName(pkg, if (cls.startsWith(".")) pkg + cls else cls)

    private val manufacturer = Build.MANUFACTURER.lowercase()
    private val brand = Build.BRAND.lowercase()
    private fun isAny(vararg names: String) = names.any { it == manufacturer || it == brand }

    val isXiaomi: Boolean get() = isAny("xiaomi", "redmi", "poco")

    /** The current phone's own background screen, or null on phones that don't add one. */
    val oem: Oem? by lazy {
        when {
            isXiaomi -> Oem(
                title = "Autostart (MIUI / HyperOS)",
                hint = "Turn on Autostart for Musify so the system doesn't stop it in the background",
                guideSlug = "xiaomi",
                screens = listOf(
                    c("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                ),
            )
            isAny("huawei") -> Oem(
                title = "App launch (Huawei)",
                hint = "Set Musify to \"Manage manually\" and keep Auto-launch and Run in background on",
                guideSlug = "huawei",
                screens = listOf(
                    c("com.huawei.systemmanager", ".startupmgr.ui.StartupNormalAppListActivity"),
                    c("com.huawei.systemmanager", ".appcontrol.activity.StartupAppControlActivity"),
                    c("com.huawei.systemmanager", ".optimize.process.ProtectActivity"),
                ),
            )
            isAny("honor") -> Oem(
                title = "App launch (Honor)",
                hint = "Set Musify to \"Manage manually\" and keep Auto-launch and Run in background on",
                guideSlug = "huawei",
                screens = listOf(
                    c("com.hihonor.systemmanager", ".startupmgr.ui.StartupNormalAppListActivity"),
                    c("com.huawei.systemmanager", ".startupmgr.ui.StartupNormalAppListActivity"),
                    c("com.huawei.systemmanager", ".optimize.process.ProtectActivity"),
                ),
            )
            isAny("oppo", "realme", "oneplus") -> Oem(
                title = "Auto launch (ColorOS)",
                hint = "Allow Musify to auto launch, and set its battery use to \"Allow background activity\"",
                guideSlug = when {
                    isAny("oneplus") -> "oneplus"
                    isAny("realme") -> "realme"
                    else -> "oppo"
                },
                screens = listOf(
                    c("com.coloros.safecenter", ".startupapp.StartupAppListActivity"),
                    c("com.coloros.safecenter", ".permission.startup.StartupAppListActivity"),
                    c("com.oplus.safecenter", ".startupapp.StartupAppListActivity"),
                    c("com.oppo.safe", ".permission.startup.StartupAppListActivity"),
                    c("com.oneplus.security", ".chainlaunch.view.ChainLaunchAppListActivity"),
                ),
            )
            isAny("vivo", "iqoo") -> Oem(
                title = "Background activity (vivo)",
                hint = "Allow Musify to run in the background and auto-start",
                guideSlug = "vivo",
                screens = listOf(
                    c("com.vivo.permissionmanager", ".activity.BgStartUpManagerActivity"),
                    c("com.iqoo.secure", ".ui.phoneoptimize.BgStartUpManager"),
                    c("com.iqoo.secure", ".ui.phoneoptimize.AddWhiteListActivity"),
                ),
            )
            isAny("samsung") -> Oem(
                title = "Background usage (Samsung)",
                hint = "Make sure Musify isn't in Sleeping or Deep sleeping apps",
                guideSlug = "samsung",
                screens = listOf(
                    c("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
                    c("com.samsung.android.sm", ".ui.battery.BatteryActivity"),
                ),
            )
            isAny("infinix", "tecno", "itel") -> Oem(
                title = "App launch (Phone Master)",
                hint = "Turn on Musify in App Launch so Phone Master doesn't stop it in the background",
                guideSlug = "tecno",
                screens = listOf(
                    c("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
                ),
            )
            isAny("asus") -> Oem(
                title = "Auto-start (Asus)",
                hint = "Allow Musify to auto-start",
                guideSlug = "asus",
                screens = listOf(
                    c("com.asus.mobilemanager", ".autostart.AutoStartActivity"),
                    c("com.asus.mobilemanager", ".entry.FunctionActivity"),
                    c("com.asus.mobilemanager", ".powersaver.PowerSaverSettings"),
                ),
            )
            isAny("meizu") -> Oem(
                title = "Background management (Meizu)",
                hint = "Allow Musify to run in the background",
                guideSlug = "meizu",
                screens = listOf(c("com.meizu.safe", ".permission.SmartBGActivity")),
            )
            isAny("nokia", "hmd global") -> Oem(
                title = "Battery exceptions (Nokia)",
                hint = "Add Musify to the power saving exceptions",
                guideSlug = "nokia",
                screens = listOf(c("com.evenwell.powersaving.g3", ".exception.PowerSaverExceptionActivity")),
            )
            isAny("letv", "leeco") -> Oem(
                title = "Autoboot (LeEco)",
                hint = "Allow Musify to start automatically",
                guideSlug = "general",
                screens = listOf(c("com.letv.android.letvsafe", ".AutobootManageActivity")),
            )
            else -> null
        }
    }

    /** The phone's brand, for display ("Xiaomi", "Infinix"; some report it in capitals). */
    val brandName: String
        get() = Build.MANUFACTURER.lowercase().replaceFirstChar { it.uppercase() }

    /** dontkillmyapp.com guide for this phone (the general page on unknown brands). */
    val guideUrl: String
        get() = "https://dontkillmyapp.com/" + (oem?.guideSlug ?: guideSlugFor(manufacturer))

    private fun guideSlugFor(m: String) = when (m) {
        "google", "sony", "motorola", "lenovo", "nokia", "asus", "samsung" -> m
        else -> "general"
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Lets the user allow (or review) unrestricted background running.
     *
     * - Xiaomi/MIUI: the system request is routed to MIUI's battery saver page, which closes
     *   immediately when opened that way. Opening that page directly, with the app named, keeps it
     *   open and shows Musify's "No restrictions" setting, which is the one that matters on MIUI.
     * - Elsewhere: ask with the system dialog; if already allowed (that dialog would just close),
     *   open the battery optimization list so the setting can still be reviewed.
     */
    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        if (isXiaomi && openMiuiBatterySaver(context)) return
        if (!isIgnoringBatteryOptimizations(context)) {
            val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:${context.packageName}"))
            if (tryStart(context, direct)) return
        }
        tryStart(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) ||
            openAppDetails(context)
    }

    private fun openMiuiBatterySaver(context: Context): Boolean {
        val label = context.applicationInfo.loadLabel(context.packageManager).toString()
        val intent = Intent()
            .setComponent(ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
            .putExtra("package_name", context.packageName)
            .putExtra("package_label", label)
        return tryStart(context, intent)
    }

    /** Opens the brand's own background screen; falls back to the app's system settings page. */
    fun openOemSettings(context: Context): Boolean {
        val screens = oem?.screens.orEmpty()
        return screens.any { tryStart(context, Intent().setComponent(it)) } || openAppDetails(context)
    }

    fun openGuide(context: Context): Boolean =
        tryStart(context, Intent(Intent.ACTION_VIEW, Uri.parse(guideUrl)))

    fun openAppDetails(context: Context): Boolean = tryStart(
        context,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
    )

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        false
    }
}
