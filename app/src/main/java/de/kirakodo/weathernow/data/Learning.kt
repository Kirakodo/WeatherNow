package de.kirakodo.weathernow.data

/** Lernt aus der Antwort auf "Regnet es gerade?" für den jeweiligen Ort. */
object Learning {
    fun feedback(prefs: Prefs, f: Forecast, userSaysRain: Boolean) {
        val id = f.placeId
        val predicted = f.raining
        val hit = predicted == userSaysRain
        prefs.setHitRate(id, prefs.hitRate(id) * 0.9f + (if (hit) 1f else 0f) * 0.1f)
        val bias = prefs.thresholdBias(id)
        when {
            predicted && !userSaysRain -> prefs.setThresholdBias(id, bias * 1.15f) // zu empfindlich
            !predicted && userSaysRain -> prefs.setThresholdBias(id, bias * 0.85f) // zu träge
        }
        prefs.incFeedback(id)
    }
}
