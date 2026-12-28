package vu.linh.weather

import java.text.Normalizer

/**
 * English for the names that weather services give their warnings, in the languages most of them write in. Services
 * word them freely, as in "Lluvia, granizo y tormentas eléctricas", so this puts a name together from the parts it
 * knows. One with any other word in it stays as it is, because half a warning could mislead.
 */
object WarningNames {
    /** [name] itself when it isn't known, is English already, or is in [phoneLanguage], a code of two letters. */
    fun inEnglish(
        name: String,
        phoneLanguage: String,
    ): String {
        val words = wordsOf(name)
        if (ENGLISH_WORDS.containsAll(words) || VOCABULARIES[phoneLanguage]?.translate(words) != null) return name
        return VOCABULARIES.values.firstNotNullOfOrNull { it.translate(words) } ?: name
    }

    /** Without accents and capitals, which services often leave out or add. In capitals, "ß" is "SS". */
    private fun wordsOf(text: String): List<String> =
        Normalizer
            .normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(ACCENT, "")
            .replace("ß", "ss")
            .split(NO_WORD)
            .filter(String::isNotEmpty)

    private class Vocabulary(
        /** Words that add nothing, such as "and" or "warning". */
        fillers: String,
        /** On each line an English name, a colon, and what it is called in this language, separated by commas. */
        names: String,
    ) {
        private val fillers = wordsOf(fillers).toSet()
        private val english: Map<List<String>, String> =
            names
                .trimIndent()
                .lines()
                .flatMap { line ->
                    val (name, originals) = line.split(": ")
                    originals.split(", ").map { wordsOf(it) to name }
                }.toMap()
        val englishWords = english.values.flatMap(::wordsOf)
        private val longest = english.keys.maxOf { it.size }

        /** Null when a word isn't known, or none says what the warning is of. */
        fun translate(words: List<String>): String? {
            val parts = mutableListOf<String>()
            var at = 0
            while (at < words.size) {
                // The longest, so that a tropical storm isn't taken for a storm.
                val length = (minOf(longest, words.size - at) downTo 1).find { words.subList(at, at + it) in english }
                if (length != null) {
                    parts += english.getValue(words.subList(at, at + length))
                } else if (words[at] !in fillers) {
                    return null
                }
                at += length ?: 1
            }
            return joined(parts.distinct())
        }

        /** Such as "Rain, hail and thunderstorms". */
        private fun joined(parts: List<String>): String? {
            if (parts.size < 2) return parts.firstOrNull()
            val all = listOf(parts.first()) + parts.drop(1).map { it.replaceFirstChar(Char::lowercase) }
            return "${all.dropLast(1).joinToString(", ")} and ${all.last()}"
        }
    }

    private val ACCENT = Regex("\\p{Mn}+")
    private val NO_WORD = Regex("[^\\p{L}\\p{N}]+")

    private val VOCABULARIES =
        mapOf(
            "pt" to
                Vocabulary(
                    fillers = "aviso alerta de do da por para com e",
                    names = """
                        Heat wave: onda de calor
                        Cold wave: onda de frio, friagem
                        Heat: calor
                        Intense heat: calor intenso
                        Extreme heat: calor extremo
                        Cold: frio
                        Intense cold: frio intenso
                        Extreme cold: frio extremo
                        High temperatures: temperatura elevada, temperaturas elevadas, temperatura alta, temperaturas altas
                        Low temperatures: temperatura baixa, temperaturas baixas, baixa temperatura, baixas temperaturas
                        Hot weather: tempo quente
                        Dry weather: tempo seco
                        Drop in temperature: declínio de temperatura, queda de temperatura
                        Low humidity: baixa umidade, baixa umidade do ar, baixa umidade relativa do ar, umidade baixa
                        Rain: chuva, chuvas, precipitação
                        Heavy rain: chuva forte, chuvas fortes, chuva intensa, chuvas intensas, precipitação forte, precipitação intensa
                        Persistent rain: chuva persistente, chuvas persistentes
                        Rain accumulation: acumulado de chuva, acumulados de chuva
                        Storm: tempestade, tempestades, temporal, temporais, tempestade local convectiva
                        Tropical storm: tempestade tropical
                        Thunderstorms: trovoada, trovoadas, tempestade elétrica, tempestades elétricas, tempestade de raios
                        Lightning: raios, descargas elétricas
                        Hail: granizo, queda de granizo
                        Wind: vento, ventos
                        Strong wind: vento forte, ventos fortes, vento intenso, ventos intensos
                        Windstorm: vendaval, vendavais
                        Coastal winds: vento costeiro, ventos costeiros
                        Tornado: tornado, tornados
                        Cyclone: ciclone
                        Tropical cyclone: ciclone tropical
                        Hurricane: furacão
                        Snow: neve, queda de neve
                        Frost: geada, geadas
                        Fog: nevoeiro, neblina, nevoeiro denso
                        Rough sea: agitação marítima, mar agitado, mar grosso, ressaca, ressaca do mar
                        Drought: seca, estiagem
                        Dust: poeira
                        Dust storm: tempestade de poeira
                        Sandstorm: tempestade de areia
                        Flooding: inundação, inundações, alagamento, alagamentos, enchente, enchentes, cheia, cheias
                        Flash flooding: enxurrada, enxurradas, inundação repentina, inundações repentinas
                        Landslides: deslizamento, deslizamentos, deslizamento de terra, deslizamentos de terra
                        Wildfire: incêndio florestal, incêndios florestais
                    """,
                ),
            "es" to
                Vocabulary(
                    fillers = "aviso alerta advertencia de del por para con y e",
                    names = """
                        Heat wave: ola de calor
                        Cold wave: ola de frío
                        Heat: calor
                        Intense heat: calor intenso
                        Extreme heat: calor extremo
                        Cold: frío
                        Intense cold: frío intenso
                        Extreme cold: frío extremo
                        High temperatures: temperaturas máximas, temperatura máxima, temperaturas máximas elevadas, altas temperaturas, temperaturas altas, temperaturas elevadas
                        Low temperatures: temperaturas mínimas, temperatura mínima, bajas temperaturas, temperaturas bajas
                        High feels-like temperature: sensación térmica elevada
                        Drop in temperature: descenso de temperatura, descenso de temperaturas, descenso de la temperatura
                        Rain: lluvia, lluvias, precipitación, precipitaciones
                        Heavy rain: lluvia fuerte, lluvias fuertes, lluvia intensa, lluvias intensas, precipitaciones intensas, precipitaciones fuertes
                        Persistent rain: lluvias persistentes, lluvia persistente
                        Storm: tormenta, tormentas, temporal
                        Severe storm: tormenta fuerte, tormentas fuertes, tormenta severa, tormentas severas, tormentas intensas
                        Tropical storm: tormenta tropical
                        Thunderstorms: tormenta eléctrica, tormentas eléctricas, actividad eléctrica
                        Lightning: rayos, descargas eléctricas
                        Hail: granizo, granizada, granizadas
                        Wind: viento, vientos
                        Strong wind: viento fuerte, vientos fuertes, viento intenso, vientos intensos, viento violento
                        Windy conditions: condiciones ventosas
                        Gusts: ráfagas, ráfagas de viento, ráfagas fuertes
                        Dry Zonda wind: viento zonda, zonda
                        Coastal winds: vientos costeros, viento costero
                        Tornado: tornado, tornados
                        Cyclone: ciclón
                        Tropical cyclone: ciclón tropical
                        Hurricane: huracán
                        Snow: nieve, nieves, nevada, nevadas
                        Heavy snow: nevadas fuertes, nevada fuerte, nevadas intensas
                        Snowstorm: tormenta de nieve
                        Frost: helada, heladas
                        Ice: hielo
                        Fog: niebla, nieblas, neblina, niebla densa
                        Rough sea: oleaje, oleajes, mar agitado, marejada, marejadas
                        High tide: marea alta
                        Coastal hazards: fenómenos costeros
                        Drought: sequía
                        Dust: polvo, polvo en suspensión, calima
                        Dust storm: tormenta de polvo
                        Sandstorm: tormenta de arena
                        Avalanches: aludes, avalanchas, alud, avalancha
                        Thaw: deshielo, deshielos
                        Flooding: inundación, inundaciones, crecida, crecidas
                        Urban flooding: inundación urbana, inundaciones urbanas
                        Flash flooding: inundación repentina, inundaciones repentinas, inundación súbita, crecida repentina, crecidas repentinas
                        Landslides: deslizamiento, deslizamientos, deslizamiento de tierra, deslizamientos de tierra, deslaves
                        Wildfire: incendio forestal, incendios forestales
                    """,
                ),
            "fr" to
                Vocabulary(
                    fillers = "avis alerte vigilance de des du d l la les pour au aux et",
                    names = """
                        Heat wave: canicule, vague de chaleur, vagues de chaleur
                        Cold wave: vague de froid
                        Heat: chaleur
                        Intense heat: forte chaleur, fortes chaleurs
                        Extreme heat: chaleur extrême
                        Cold: froid
                        Intense cold: grand froid
                        Extreme cold: froid extrême
                        High temperatures: température élevée, températures élevées, fortes températures, hautes températures
                        Low temperatures: basses températures, températures basses
                        Rain: pluie, pluies, précipitations
                        Heavy rain: forte pluie, fortes pluies, pluie forte, pluies fortes, fortes précipitations, pluies intenses, pluies diluviennes
                        Storm: tempête, tempêtes
                        Tropical storm: tempête tropicale
                        Thunderstorms: orage, orages
                        Severe thunderstorms: orages violents, orage violent, orages forts, forts orages
                        Lightning: foudre
                        Hail: grêle
                        Wind: vent, vents
                        Strong wind: vent fort, vents forts, vent violent, vents violents
                        Gusts: rafales, rafales de vent, fortes rafales
                        Tornado: tornade, tornades
                        Cyclone: cyclone
                        Tropical cyclone: cyclone tropical
                        Hurricane: ouragan
                        Snow: neige, chute de neige, chutes de neige
                        Heavy snow: fortes chutes de neige
                        Snowstorm: tempête de neige
                        Frost: gel, gelée, gelées
                        Black ice: verglas
                        Fog: brouillard, brouillards, brouillard dense
                        Rough sea: mer agitée, forte houle, houle, vagues
                        Coastal flooding: vagues submersion, submersion marine, submersion
                        Drought: sécheresse
                        Dust: poussière, poussières, brume de poussière
                        Dust storm: tempête de poussière
                        Sandstorm: tempête de sable, vent de sable, vents de sable
                        Avalanches: avalanche, avalanches
                        Flooding: inondation, inondations, crue, crues
                        Flash flooding: crue soudaine, crues soudaines, crue éclair, crues éclair, inondations soudaines
                        Landslides: glissement de terrain, glissements de terrain
                        Wildfire: feu de forêt, feux de forêt, incendie de forêt
                    """,
                ),
            "de" to
                Vocabulary(
                    fillers = "amtliche warnung unwetterwarnung vor und mit",
                    names = """
                        Heat wave: Hitzewelle
                        Cold wave: Kältewelle
                        Heat: Hitze, Hitzewarnung
                        Intense heat: starke Hitze, starke Wärmebelastung
                        Extreme heat: extreme Hitze, extreme Wärmebelastung
                        Cold: Kälte, Kältewarnung
                        Extreme cold: extreme Kälte
                        High temperatures: hohe Temperaturen
                        Low temperatures: tiefe Temperaturen, niedrige Temperaturen
                        Rain: Regen, Regenwarnung
                        Heavy rain: Starkregen, heftiger Starkregen, starker Regen
                        Extremely heavy rain: extrem heftiger Starkregen
                        Persistent rain: Dauerregen, ergiebiger Dauerregen
                        Extremely persistent rain: extrem ergiebiger Dauerregen
                        Storm: Unwetter
                        Tropical storm: Tropensturm
                        Thunderstorms: Gewitter, Gewitterwarnung
                        Severe thunderstorms: starkes Gewitter, starke Gewitter, schweres Gewitter, schwere Gewitter
                        Hail: Hagel, Hagelschlag
                        Wind: Wind, Windwarnung
                        Strong wind: Starkwind
                        Gusts: Böen, Windböen
                        Gale: Sturm, Sturmwarnung
                        Severe gale: schwerer Sturm
                        Gale-force gusts: Sturmböen
                        Severe gale-force gusts: schwere Sturmböen
                        Violent storm gusts: orkanartige Böen
                        Hurricane-force winds: Orkan, Orkanböen
                        Extreme hurricane-force winds: extreme Orkanböen
                        Tornado: Tornado, Tornados
                        Hurricane: Hurrikan
                        Snow: Schnee, Schneefall
                        Light snow: leichter Schneefall
                        Heavy snow: starker Schneefall
                        Extremely heavy snow: extrem starker Schneefall
                        Snowstorm: Schneesturm
                        Drifting snow: Schneeverwehung, Schneeverwehungen
                        Heavy drifting snow: starke Schneeverwehung, starke Schneeverwehungen
                        Frost: Frost
                        Severe frost: strenger Frost
                        Icy roads: Glätte, Straßenglätte
                        Black ice: Glatteis
                        Fog: Nebel, Nebelwarnung, dichter Nebel
                        Storm surge: Sturmflut
                        Drought: Dürre, Trockenheit
                        Avalanches: Lawinen, Lawine
                        Thaw: Tauwetter
                        Heavy thaw: starkes Tauwetter
                        Flooding: Hochwasser, Überschwemmung, Überschwemmungen
                        Flash flooding: Sturzflut, Sturzfluten
                        Landslides: Erdrutsch, Erdrutsche
                        Wildfire: Waldbrand, Waldbrände
                        Risk of wildfire: Waldbrandgefahr
                    """,
                ),
            "it" to
                Vocabulary(
                    fillers = "avviso allerta di del della l da per con e",
                    // Without "gelo", which is frost here but ice in Portuguese.
                    names = """
                        Heat wave: ondata di calore, ondate di calore
                        Cold wave: ondata di freddo, ondata di gelo
                        Heat: caldo
                        Intense heat: caldo intenso
                        Extreme heat: caldo estremo
                        Cold: freddo
                        Intense cold: freddo intenso
                        Extreme cold: freddo estremo
                        High temperatures: temperature elevate, alte temperature, temperature alte
                        Low temperatures: basse temperature, temperature basse
                        Rain: pioggia, piogge, precipitazioni
                        Heavy rain: pioggia forte, piogge forti, forti piogge, piogge intense, precipitazioni intense
                        Storm: tempesta
                        Gale: burrasca
                        Tropical storm: tempesta tropicale
                        Thunderstorms: temporale, temporali
                        Severe thunderstorms: temporali forti, forti temporali, temporali intensi
                        Lightning: fulmini
                        Hail: grandine, grandinate
                        Wind: vento, venti
                        Strong wind: vento forte, venti forti, forte vento, forti venti
                        Gusts: raffiche, raffiche di vento
                        Tornado: tornado, tromba d'aria, trombe d'aria
                        Cyclone: ciclone
                        Hurricane: uragano
                        Snow: neve, nevicata, nevicate
                        Heavy snow: forti nevicate, nevicate intense
                        Snowstorm: tempesta di neve, bufera di neve
                        Frost: gelate, gelata, brina
                        Ice: ghiaccio
                        Fog: nebbia, nebbie, nebbia fitta
                        Rough sea: mareggiata, mareggiate, mare agitato, mare mosso
                        High tide: acqua alta, alta marea
                        Drought: siccità
                        Avalanches: valanga, valanghe
                        Flooding: alluvione, alluvioni, inondazione, inondazioni, allagamenti
                        Flash flooding: alluvione lampo, alluvioni lampo
                        Landslides: frana, frane
                        Wildfire: incendio boschivo, incendi boschivi
                    """,
                ),
            "nl" to
                Vocabulary(
                    fillers = "waarschuwing voor en met",
                    // Without "mist", which would make fog of an English one.
                    names = """
                        Heat wave: hittegolf
                        Cold wave: koudegolf
                        Heat: hitte
                        Extreme heat: extreme hitte
                        Cold: kou
                        Extreme cold: extreme kou
                        High temperatures: hoge temperaturen
                        Low temperatures: lage temperaturen
                        Rain: regen
                        Heavy rain: zware regen, zware regenval, hevige regen, hevige regenval
                        Storm: storm
                        Tropical storm: tropische storm
                        Thunderstorms: onweer, onweersbuien
                        Severe thunderstorms: zwaar onweer, zware onweersbuien
                        Lightning: bliksem
                        Hail: hagel
                        Wind: wind
                        Strong wind: harde wind, sterke wind
                        Gusts: windstoten
                        Severe gusts: zware windstoten, zeer zware windstoten
                        Tornado: tornado, windhoos, windhozen
                        Hurricane: orkaan
                        Snow: sneeuw, sneeuwval
                        Heavy snow: zware sneeuwval
                        Snowstorm: sneeuwstorm
                        Frost: vorst
                        Icy roads: gladheid
                        Black ice: ijzel
                        Fog: dichte mist
                        Rough sea: ruwe zee, hoge golven
                        Drought: droogte
                        Flooding: overstroming, overstromingen, wateroverlast
                        Flash flooding: plotselinge overstroming, plotselinge overstromingen
                        Landslides: aardverschuiving, aardverschuivingen
                        Wildfire: natuurbrand, natuurbranden, bosbrand, bosbranden
                    """,
                ),
        )

    /** A name of only these is English already, though some are words of other languages too, such as "storm". */
    private val ENGLISH_WORDS = VOCABULARIES.values.flatMap(Vocabulary::englishWords).toSet()
}
