package vu.linh.weather

import org.junit.Assert.assertEquals
import org.junit.Test

class WarningNamesTest {
    private fun check(vararg names: Pair<String, String>) {
        for ((name, english) in names) {
            assertEquals(name, english, WarningNames.inEnglish(name, phoneLanguage = "en"))
        }
    }

    /** As of December 27, 2026, in the feeds of INMET and of the civil defense. */
    @Test
    fun `knows the names that Brazil's services were using`() =
        check(
            "Tempestade" to "Storm",
            "Chuvas Intensas" to "Heavy rain",
            "Baixa Umidade" to "Low humidity",
            "Onda de Calor" to "Heat wave",
            "Acumulado de Chuva" to "Rain accumulation",
            "BAIXA UMIDADE DO AR" to "Low humidity",
            "TEMPESTADE LOCAL/CONVECTIVA - CHUVAS INTENSAS" to "Storm and heavy rain",
        )

    @Test
    fun `knows the usual names in each language`() =
        check(
            "Chuva forte" to "Heavy rain",
            "Aviso de Chuvas Intensas" to "Heavy rain",
            "Inundación urbana" to "Urban flooding",
            "Vigilance orages" to "Thunderstorms",
            "STURMBÖEN" to "Gale-force gusts",
            "Allerta temporali" to "Thunderstorms",
            "Zware windstoten" to "Severe gusts",
            "Calor extremo" to "Extreme heat",
            "Gelo" to "Frost",
            "STRASSENGLÄTTE" to "Icy roads",
        )

    /** All but the last two are from the feeds of December 2026. */
    @Test
    fun `puts together what services write freely`() =
        check(
            "Lluvia, granizo y tormentas electricas tormenta eléctrica" to "Rain, hail and thunderstorms",
            "Temperaturas maximas elevadas / ola de calor" to "High temperatures and heat wave",
            "SENSACIÓN TÉRMICA ELEVADA" to "High feels-like temperature",
            "Poussière  Vent" to "Dust and wind",
            "Vigilance pluie-inondation" to "Rain and flooding",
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
            "INCÊNDIO FLORESTAL - INCÊNDIOS EM ÁREAS NÃO PROTEGIDAS, COM REFLEXOS NA QUALIDADE DO AR",
            "Severe Thunderstorm Warning",
            "Wind Advisory",
            "Wind storm",
            "Alerta de vent de sable",
        ).forEach { check(it to it) }

    @Test
    fun `leaves alone what is in the phone's language`() {
        assertEquals("Onda de Calor", WarningNames.inEnglish("Onda de Calor", phoneLanguage = "pt"))
        assertEquals("the same in Portuguese", "Granizo", WarningNames.inEnglish("Granizo", phoneLanguage = "es"))
        assertEquals("Heat wave", WarningNames.inEnglish("Onda de Calor", phoneLanguage = "es"))
    }
}
