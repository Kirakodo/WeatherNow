package de.kirakodo.weathernow.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LocationAddressTest {
    private val old = Place(Place.GPS_ID, "Mein Standort", "Alte Straße 1, Potsdam", 52.40, 13.06, true)

    @Test fun neueAdresseGewinnt() =
        assertEquals("Neue Straße 2, Berlin", LocationHelper.addressAfterMove(old, 52.52, 13.40, "Neue Straße 2, Berlin"))

    @Test fun ohneAdresseAmSelbenOrtBleibtDieAlte() =
        assertEquals("Alte Straße 1, Potsdam", LocationHelper.addressAfterMove(old, 52.401, 13.061, null))

    @Test fun ohneAdresseNachOrtswechselKeineFalscheAdresse() {
        assertEquals("", LocationHelper.addressAfterMove(old, 52.52, 13.40, null))
        assertEquals("", LocationHelper.addressAfterMove(old, 52.52, 13.40, ""))
    }
}
