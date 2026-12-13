package io.github.yyusufak.yurtnet.ui.settings

import java.util.Locale

/** Whether the "allow autostart" guide card applies to this phone. Pure so it can be tested without a device. */
object AutostartGuide {
    private val MAKERS = setOf("xiaomi", "redmi", "poco")

    /** Xiaomi, Redmi and POCO (MIUI / HyperOS) kill apps that are not allowed to "autostart"; match either field. */
    fun appliesTo(manufacturer: String?, brand: String?): Boolean =
        listOf(manufacturer, brand).any { it?.trim()?.lowercase(Locale.ROOT) in MAKERS }
}
