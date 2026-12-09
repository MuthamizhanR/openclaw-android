package ai.openclaw.standalone.node

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class DeviceTelemetry(private val context: Context) {

    fun collectJson(): JsonObject {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val memTotalMb = memInfo.totalMem / (1024L * 1024L)
        val memUsedMb = (memInfo.totalMem - memInfo.availMem) / (1024L * 1024L)

        val stat = StatFs(context.filesDir.path)
        val totalBytes = stat.blockCountLong * stat.blockSizeLong
        val availBytes = stat.availableBlocksLong * stat.blockSizeLong
        val storageTotalGb = (totalBytes / (1024.0 * 1024.0 * 1024.0))
        val storageAvailGb = (availBytes / (1024.0 * 1024.0 * 1024.0))

        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val launcherApps = getLauncherApps()

        return buildJsonObject {
            put("deviceModel", Build.MODEL ?: "unknown")
            put("manufacturer", Build.MANUFACTURER ?: "unknown")
            put("androidVersion", Build.VERSION.RELEASE ?: "unknown")
            put("sdkInt", Build.VERSION.SDK_INT)
            put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a")
            put("memoryUsedMb", memUsedMb)
            put("memoryTotalMb", memTotalMb)
            put("storageAvailGb", "%.2f".format(storageAvailGb).toDouble())
            put("storageTotalGb", "%.2f".format(storageTotalGb).toDouble())
            put("batteryPct", batteryPct)
            put("isCharging", charging)
            put("installedAppsCount", launcherApps.size)
        }
    }

    fun getLauncherApps(): List<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = context.packageManager
        val resolved = pm.queryIntentActivities(intent, 0)
        return resolved.map { info ->
            val label = info.loadLabel(pm)?.toString().orEmpty()
            val pkg = info.activityInfo.packageName
            if (label.isNotBlank()) "$label ($pkg)" else pkg
        }.distinct().sorted()
    }

    fun getLauncherAppsJson(): JsonArray = buildJsonArray {
        getLauncherApps().forEach { add(JsonPrimitive(it)) }
    }
}
