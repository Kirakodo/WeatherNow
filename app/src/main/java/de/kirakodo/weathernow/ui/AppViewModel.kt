package de.kirakodo.weathernow.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.glance.appwidget.updateAll
import de.kirakodo.weathernow.Notifications
import de.kirakodo.weathernow.data.Forecast
import de.kirakodo.weathernow.data.Learning
import de.kirakodo.weathernow.data.LocationHelper
import de.kirakodo.weathernow.data.Net
import de.kirakodo.weathernow.data.Place
import de.kirakodo.weathernow.data.Prefs
import de.kirakodo.weathernow.data.RadarRepository
import de.kirakodo.weathernow.data.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val places: List<Place> = emptyList(),
    val selected: Place? = null,
    val forecast: Forecast? = null,
    val forecasts: Map<String, Forecast> = emptyMap(),
    val loading: Boolean = false,
    val error: String? = null,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val settingsVersion: Int = 0,
    val feedbackThanks: Boolean = false,
    /** Neuere App-Version, falls vorhanden */
    val updateVersion: String? = null,
    /** Kein Internet: es werden die zuletzt geladenen Daten weitergezählt. */
    val offline: Boolean = false,
    /** Aus einer Gewitter-Meldung geöffnet: Gewitter-Karte zeigen. */
    val openStorm: Boolean = false,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var loadJob: Job? = null
    private val stopWatch: () -> Unit

    init {
        // Heimat aus v0.3.6 als Ort „Zuhause“ übernehmen
        if (prefs.hasHome && prefs.places.none { it.id == de.kirakodo.weathernow.data.Prefs.HOME_ID }) prefs.setHome(prefs.homeLabel, prefs.homeLat, prefs.homeLon)
        prefs.dropTuya()
        reloadPlaces()
        // Zuletzt geladene Vorhersagen sofort zeigen (auch ohne Internet), auf „jetzt“ vorgerückt
        val cached = agedCache()
        _state.update { it.copy(theme = prefs.themeMode, forecasts = cached, forecast = cached[prefs.selectedPlaceId], offline = !Net.online(app)) }
        // Internet wieder da: sofort neu laden statt bis zur nächsten Minute zu warten
        stopWatch = Net.watch(app) { if (_state.value.offline) refresh() }
        checkUpdate(false)
        // Bleibt die App lange offen, trotzdem regelmäßig nach Updates sehen
        viewModelScope.launch { while (true) { kotlinx.coroutines.delay(2 * 60_000L); if (inForeground) checkUpdate(false) } }
        viewModelScope.launch {
            while (true) {
                refresh()
                delay(60_000) // jede Minute neu berechnen, solange die App offen ist
            }
        }
    }

    override fun onCleared() { stopWatch(); super.onCleared() }

    /** Gespeicherte Vorhersagen aller Orte, auf die aktuelle Minute vorgerückt (zu alte fallen weg). */
    private fun agedCache(): Map<String, Forecast> =
        prefs.places.mapNotNull { p -> prefs.loadForecast(p.id)?.aged()?.let { p.id to it } }.toMap()

    /** Offline oder Dienst nicht erreichbar: weiter mit den zuletzt geladenen Daten. */
    private suspend fun useCache(offline: Boolean, error: String?) {
        val cached = agedCache()
        _state.update { it.copy(loading = false, offline = offline, error = error, forecasts = cached, forecast = cached[prefs.selectedPlaceId]) }
        de.kirakodo.weathernow.widget.Widgets.updateAll(getApplication())
    }

    private fun reloadPlaces() = _state.update { it.copy(places = prefs.places, selected = prefs.selectedPlace()) }

    fun refresh(gps: Boolean = true) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            if (!Net.online(ctx)) {
                reloadPlaces()
                useCache(offline = true, error = null)
                return@launch
            }
            _state.update { it.copy(loading = true, error = null, offline = false) }
            if (gps) runCatching { LocationHelper.refreshGps(ctx, prefs) }
            reloadPlaces()
            val place = prefs.selectedPlace()
            val result = runCatching { RadarRepository.forecast(place, prefs) }
            result.onSuccess { f ->
                _state.update { it.copy(forecast = f, forecasts = it.forecasts + (f.placeId to f), loading = false) }
                if (prefs.liveStatus) Notifications.live(ctx, place, f)
                de.kirakodo.weathernow.widget.Widgets.updateAll(ctx)
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                val off = !Net.online(ctx)
                useCache(offline = off, error = if (off) null else "Keine Verbindung zum Wetterdienst (${e.message ?: "Fehler"})")
            }
            if (!Net.online(ctx)) return@launch
            // Favoriten im Hintergrund nachladen (für die Orte-Liste)
            // nur Orte, deren Vorhersage älter als 5 Minuten ist (schneller Ortswechsel, weniger Datenverbrauch)
            val fresh = System.currentTimeMillis() - 5 * 60_000
            for (p in prefs.places.filter { it.id != place.id && (_state.value.forecasts[it.id]?.dataAtMillis ?: 0) < fresh }) {
                runCatching { RadarRepository.forecast(p, prefs) }.onSuccess { f ->
                    _state.update { it.copy(forecasts = it.forecasts + (f.placeId to f)) }
                }
            }
        }
    }

    /** Nur bei sichtbarer App regelmäßig prüfen (setzt MainActivity). */
    @Volatile var inForeground = false

    fun checkUpdate(force: Boolean) {
        if (!Net.online(getApplication())) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            de.kirakodo.weathernow.data.RemoteConfig.refresh(getApplication(), force)
            val u = de.kirakodo.weathernow.data.UpdateChecker.check(getApplication(), prefs, force, if (force) 0L else 60_000L)
            _state.update { it.copy(updateVersion = u?.version) }
        }
    }

    fun openStorm(v: Boolean) = _state.update { it.copy(openStorm = v) }

    fun select(p: Place) {
        prefs.selectedPlaceId = p.id
        reloadPlaces()
        val cached = _state.value.forecasts[p.id]
        _state.update { it.copy(forecast = cached, error = null) }
        // Ortswechsel: sofort die vorhandene Vorhersage zeigen, nur neu laden, wenn sie älter als 2 Minuten ist
        if (cached == null || System.currentTimeMillis() - cached.dataAtMillis > 2 * 60_000) refresh(gps = p.isGps)
    }

    /** Ort speichern (neu oder bearbeitet). asHome = als einziges Zuhause festlegen. */
    fun savePlace(p: Place, asHome: Boolean) {
        val wasHome = p.id == Prefs.HOME_ID
        if (asHome) {
            if (!wasHome) prefs.removePlace(p.id)
            prefs.setHome(p.addressLine, p.lat, p.lon, p.name, p.notify)
            if (prefs.selectedPlaceId == p.id) prefs.selectedPlaceId = Prefs.HOME_ID
            reloadPlaces(); settingsChanged(true); return
        }
        if (wasHome) {
            prefs.updatePlace(p); prefs.unsetHome(); reloadPlaces(); settingsChanged(true); return
        }
        // gleicher Ort schon vorhanden (unter 300 m)? Dann diesen aktualisieren statt doppelt anlegen.
        val dup = prefs.places.firstOrNull { !it.isGps && it.id != p.id && Math.abs(it.lat - p.lat) < 0.003 && Math.abs(it.lon - p.lon) < 0.004 }
        val target = if (dup != null && prefs.places.none { it.id == p.id }) p.copy(id = dup.id) else p
        prefs.updatePlace(target); reloadPlaces()
    }

    /** Gleicher Ort (unter 300 m) schon gespeichert? */
    fun existingNear(p: Place): Place? =
        prefs.places.firstOrNull { !it.isGps && Math.abs(it.lat - p.lat) < 0.003 && Math.abs(it.lon - p.lon) < 0.004 }
    fun removePlace(p: Place) {
        prefs.removePlace(p.id)
        if (prefs.selectedPlaceId == p.id) prefs.selectedPlaceId = Place.GPS_ID
        reloadPlaces()
    }
    fun toggleNotify(p: Place) { prefs.updatePlace(p.copy(notify = !p.notify)); reloadPlaces() }

    fun setTheme(t: ThemeMode) { prefs.themeMode = t; _state.update { it.copy(theme = t) } }
    fun settingsChanged(recompute: Boolean = false) {
        _state.update { it.copy(settingsVersion = it.settingsVersion + 1) }
        val ctx = getApplication<Application>()
        if (!prefs.liveStatus) Notifications.cancelLive(ctx)
        if (recompute) refresh(gps = false)
    }

    fun feedback(raining: Boolean) {
        val f = _state.value.forecast ?: return
        Learning.feedback(prefs, f, raining)
        _state.update { it.copy(feedbackThanks = true) }
        refresh(gps = false)
        viewModelScope.launch { delay(4000); _state.update { it.copy(feedbackThanks = false) } }
    }
}
