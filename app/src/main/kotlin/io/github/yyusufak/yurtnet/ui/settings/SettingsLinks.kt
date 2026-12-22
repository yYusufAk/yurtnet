package io.github.yyusufak.yurtnet.ui.settings

/** Web pages the settings screen opens in the browser. */
object SettingsLinks {
    const val FORGOT_PASSWORD = "https://wifi.gsb.gov.tr/forgetPasswordEdevlet.html"

    /** e-Devlet's "GSB Wi-Fi Şifre İşlemleri": where the temporary password comes from. */
    const val EDEVLET_WIFI_PASSWORD = "https://www.turkiye.gov.tr/genclik-ve-spor-gsb-wifi-sifre-islemleri"

    /** The change-password form lives on the logged-in home page of the portal. */
    const val CHANGE_PASSWORD = "https://wifi.gsb.gov.tr/"
    const val GITHUB = "https://github.com/yYusufAk/yurtnet"

    /** Where "send to a friend" points: always the newest APK. */
    const val DOWNLOAD = "$GITHUB/releases/latest"

}
