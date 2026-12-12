package de.kirakodo.weathernow

/** Welche Ausgabe läuft: GitHub-APK (mit eigenem Updater) oder Play-Store-Version (Updates nur über Google Play). */
object Store {
    val PLAY: Boolean get() = BuildConfig.IS_PLAY
    const val PLAY_URL = "https://play.google.com/store/apps/details?id=de.kirakodo.weathernow"
}
