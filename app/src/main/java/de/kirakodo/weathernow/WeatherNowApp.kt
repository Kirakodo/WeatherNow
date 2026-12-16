package de.kirakodo.weathernow

import android.app.Application
import de.kirakodo.weathernow.work.CheckWorker
import org.osmdroid.config.Configuration

class WeatherNowApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        Configuration.getInstance().apply {
            userAgentValue = "WeatherNow-Android"
            osmdroidBasePath = cacheDir
            osmdroidTileCache = java.io.File(cacheDir, "tiles")
        }
        de.kirakodo.weathernow.data.RadarMapRepository.cacheDir = filesDir
        de.kirakodo.weathernow.data.RemoteConfig.init(this)
        CheckWorker.schedule(this)
    }
}
