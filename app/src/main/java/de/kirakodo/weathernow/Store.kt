package de.kirakodo.weathernow

/** Welche Ausgabe läuft: GitHub-APK (mit eigenem Updater) oder Store-Version (Google Play / Galaxy Store, Updates nur über den Store). */
object Store {
    /** true = Store-Version: kein eigener Updater, keine Sonderberechtigungen. */
    val APP_STORE: Boolean get() = BuildConfig.IS_STORE
    val NAME: String get() = BuildConfig.STORE_NAME
    /** App-Seite im Store-App (z. B. market://… oder samsungapps://…) und als Webseite. */
    val APP_URI: String get() = BuildConfig.STORE_APP_URI
    val WEB_URL: String get() = BuildConfig.STORE_WEB_URL
}
