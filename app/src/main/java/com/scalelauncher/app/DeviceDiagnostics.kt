package com.scalelauncher.app

import android.app.ActivityManager
import android.content.Context
import android.content.pm.FeatureInfo
import android.os.Build

/** Read-only device and graphics capability information. Missing values are reported honestly. */
object DeviceDiagnostics {
    data class Item(val label: String, val value: String)

    fun collect(context: Context): List<Item> {
        val pm = context.packageManager
        val gl = runCatching {
            context.getSystemService(ActivityManager::class.java)
                .deviceConfigurationInfo.glEsVersion
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unavailable"

        val features = runCatching { pm.systemAvailableFeatures.toList() }.getOrDefault(emptyList())
        val vulkan = features.filter { it.name?.contains("vulkan", true) == true }
        val vulkanValue = if (vulkan.isEmpty()) "Not reported by Android" else vulkan.joinToString { feature ->
            val version = feature.version
            if (version > 0) "${version shr 22}.${(version shr 12) and 0x3ff}" else feature.name ?: "Available"
        }

        val memory = runCatching {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
            "${info.totalMem / (1024L * 1024L)} MB"
        }.getOrDefault("Unavailable")

        val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.takeIf { it.isNotBlank() } else null
        val socMaker = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER.takeIf { it.isNotBlank() } else null
        val rawSoc = listOfNotNull(socMaker, soc).joinToString(" ").ifBlank {
            listOf(Build.HARDWARE, Build.BOARD).filter { it.isNotBlank() && it != "unknown" }
                .distinct().joinToString(" / ").ifBlank { "Unavailable" }
        }
        val identity = listOf(Build.MANUFACTURER, Build.MODEL, Build.DEVICE, Build.BOARD,
            Build.HARDWARE, rawSoc).joinToString(" ").uppercase()
        val chipset = when {
            "SM6225" in identity && ("V2342" in identity || ("VIVO" in identity && "Y100" in identity)) -> "Qualcomm Snapdragon 685 (SM6225)"
            "SM6225-AD" in identity -> "Qualcomm Snapdragon 685 (SM6225-AD)"
            "SM6225" in identity -> "Qualcomm SM6225 (Snapdragon 680/685 family; exact variant not exposed)"
            "SM4450" in identity -> "Qualcomm Snapdragon 4 Gen 2 (SM4450)"
            "SM4375" in identity -> "Qualcomm Snapdragon 4 Gen 1 (SM4375)"
            "SM6375" in identity -> "Qualcomm Snapdragon 695 (SM6375)"
            "SM6450" in identity -> "Qualcomm Snapdragon 6 Gen 1 (SM6450)"
            "SM7435" in identity -> "Qualcomm Snapdragon 7s Gen 2 (SM7435)"
            "SM8450" in identity -> "Qualcomm Snapdragon 8 Gen 1 (SM8450)"
            "SM8550" in identity -> "Qualcomm Snapdragon 8 Gen 2 (SM8550)"
            "SM8650" in identity -> "Qualcomm Snapdragon 8 Gen 3 (SM8650)"
            "SM8750" in identity -> "Qualcomm Snapdragon 8 Elite (SM8750)"
            "SM8350" in identity -> "Qualcomm Snapdragon 888 (SM8350)"
            "SM8250" in identity -> "Qualcomm Snapdragon 865 (SM8250)"
            "MT6789H" in identity || "MT6789I" in identity || "MT6789J" in identity || "HELIO G100" in identity -> "MediaTek Helio G100 (MT6789H/I/J)"
            "MT6789T" in identity || "HELIO G200" in identity -> "MediaTek Helio G200 (MT6789T)"
            "MT6789V/CD" in identity || "MT6789" in identity -> "MediaTek MT6789 family (Helio G99/G100; exact variant not exposed)"
            "MT6781" in identity -> "MediaTek Helio G96 (MT6781)"
            "MT6785" in identity -> "MediaTek Helio G90T/G95 family (MT6785; exact variant not exposed)"
            "MT6769" in identity -> "MediaTek Helio G70/G80/G85/G88 family (MT6769; exact variant not exposed)"
            "MT6855" in identity -> "MediaTek Dimensity 930 (MT6855)"
            "MT6879" in identity -> "MediaTek Dimensity 1050 (MT6879)"
            "MT6885" in identity -> "MediaTek Dimensity 1000L (MT6885)"
            "MT6889" in identity -> "MediaTek Dimensity 1000 (MT6889)"
            "MT6985" in identity -> "MediaTek Dimensity 9200 (MT6985)"
            "MT6989" in identity -> "MediaTek Dimensity 9300 (MT6989)"
            "MT6833" in identity -> "MediaTek Dimensity 700/810 family (MT6833; exact variant not exposed)"
            "MT6853" in identity -> "MediaTek Dimensity 720/800U family (MT6853; exact variant not exposed)"
            "MT6877" in identity -> "MediaTek Dimensity 900/920 family (MT6877; exact variant not exposed)"
            "MT6893" in identity -> "MediaTek Dimensity 1200/1300 family (MT6893; exact variant not exposed)"
            "MT6895" in identity -> "MediaTek Dimensity 8100 (MT6895)"
            "MT6897" in identity -> "MediaTek Dimensity 8200 (MT6897)"
            "MT6983" in identity -> "MediaTek Dimensity 9000 (MT6983)"
            "S5E8825" in identity -> "Samsung Exynos 1280 (S5E8825)"
            "S5E8535" in identity -> "Samsung Exynos 1330 (S5E8535)"
            "S5E8835" in identity -> "Samsung Exynos 1380 (S5E8835)"
            "S5E8845" in identity -> "Samsung Exynos 1480 (S5E8845)"
            "S5E9945" in identity -> "Samsung Exynos 2400 (S5E9945)"
            "QUALCOMM" in identity || "QTI" in identity || "QCOM" in identity -> rawSoc.replace("QTI", "Qualcomm").replace("qcom", "Qualcomm")
            else -> rawSoc
        }

        return listOf(
            Item("Manufacturer", Build.MANUFACTURER),
            Item("Device model", Build.MODEL),
            Item("Chipset / SoC", chipset),
            Item("Hardware board", Build.BOARD),
            Item("CPU ABI", Build.SUPPORTED_ABIS.firstOrNull() ?: "Unavailable"),
            Item("Android version", Build.VERSION.RELEASE ?: "Unknown"),
            Item("Android API", Build.VERSION.SDK_INT.toString()),
            Item("OpenGL ES", gl),
            Item("Vulkan features", vulkanValue),
            Item("Total RAM", memory),
            Item("Screen resolution", "${context.resources.displayMetrics.widthPixels} × ${context.resources.displayMetrics.heightPixels}"),
            Item("Refresh rate", runCatching {
                val wm = context.getSystemService(android.view.WindowManager::class.java)
                "${wm.defaultDisplay.refreshRate.toInt()} Hz (reported)"
            }.getOrDefault("Unavailable"))
        )
    }
}
