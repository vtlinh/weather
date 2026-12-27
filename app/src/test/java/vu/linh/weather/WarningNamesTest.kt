package vu.linh.weather

import org.junit.Assert.assertEquals
import org.junit.Test

class WarningNamesTest {
    private fun check(vararg names: Pair<String, String>) {
        for ((name, english) in names) {
            assertEquals(name, english, WarningNames.inEnglish(name, phoneLanguage = "en"))
        }
    }

    @Test
    fun `knows the usual names in each language`() =
        check(
            "Onda de Calor" to "Heat wave",
            "Chuva forte" to "Heavy rain",
            "Aviso de Chuvas Intensas" to "Heavy rain",
            "Inundación urbana" to "Urban flooding",
            "Vigilance orages" to "Thunderstorms",
            "STURMBÖEN" to "Gale-force gusts",
            "Allerta temporali" to "Thunderstorms",
            "Zware windstoten" to "Severe gusts",
        )

    /** All but the tropical storm are from the feeds of December 2026. */
    @Test
    fun `puts together what services write freely`() =
        check(
            "Lluvia, granizo y tormentas electricas tormenta eléctrica" to "Rain, hail and thunderstorms",
            "Temperaturas maximas elevadas / ola de calor" to "High temperatures and heat wave",
            "SENSACIÓN TÉRMICA ELEVADA" to "High feels-like temperature",
            "Poussière  Vent" to "Dust and wind",
            "Tormenta tropical" to "Tropical storm",
        )

    @Test
    fun `leaves alone what it knows only in part, or not at all`() =
        listOf(
            "Vientos Fuertes por Empuje Frío #7",
            "Fin de lluvias intensas",
            "Aviso",
            "Alerta de",
            "",
            "大风",
            "Severe Thunderstorm Warning",
            "Wind Advisory",
            "Alerta de vent de sable",
        ).forEach { check(it to it) }

    @Test
    fun `leaves alone what is in the phone's language`() {
        assertEquals("Onda de Calor", WarningNames.inEnglish("Onda de Calor", phoneLanguage = "pt"))
        assertEquals("the same in Portuguese", "Granizo", WarningNames.inEnglish("Granizo", phoneLanguage = "es"))
        assertEquals("Heat wave", WarningNames.inEnglish("Onda de Calor", phoneLanguage = "es"))
    }
}
