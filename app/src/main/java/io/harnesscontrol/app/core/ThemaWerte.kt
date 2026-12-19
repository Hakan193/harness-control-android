package io.harnesscontrol.app.core

/**
 * Alle benannten Werte des Aussehens an einer Stelle (0.9.5): Farben (ARGB), Radien (dp), Deckkraft und Mischungen.
 * Reines Kotlin ohne Compose, damit es testbar ist und das spaetere Themenstudio darauf aufbauen kann. Die Palette der Hell/Dunkel-Themen bleibt in [AppPalette].
 * Ein Wachter-Test (ThemaWerteWaechterTest) verhindert neue Festwerte (`Color(0x..)`, `RoundedCornerShape(<Zahl>.dp)`, `.copy(alpha = <Zahl>)`) im Bildschirmcode.
 */
object ThemaWerte {
    // ---- Gold (die einzige Handlungsfarbe) ----
    const val GOLD = 0xFFD49F37.toInt()
    const val GOLD_HELL = 0xFFEBBE6B.toInt()
    const val GOLD_DUNKEL = 0xFF8E6924.toInt()

    // ---- Flaechen und Texte ("Ruhe"); je Wert die Rolle im Material-Schema ----
    /** Dunkel, RGB. t1 = foreground, t2 = mutedForeground, t3 = text3, s1 = card, s2 = muted/secondary, s3 = accent (eigene Blase), line = border, line2 = input (Raender), gold = primary. */
    val DUNKEL: Map<String, Int> = mapOf(
        "background" to 0x12100E, "foreground" to 0xF3EDE1, "card" to 0x1A1714, "primary" to 0xDDAA4B, "primaryForeground" to 0x1C1306,
        "secondary" to 0x241F1A, "muted" to 0x241F1A, "mutedForeground" to 0xCDC5B6, "accent" to 0x302A23, "destructive" to 0xE07A62,
        "destructiveForeground" to 0x1A0B07, "border" to 0x352F27, "input" to 0x756C5C, "primaryText" to 0xDDAA4B, "ok" to 0x87A55F,
        "text3" to 0xA59D8E, "goldRand" to 0x644F29,
    )

    /** Hell: eigene Ableitung (der Entwurf zeichnet nur dunkel): warmes Papier, dunkles Bernstein als Akzent, gleiche Rollen. */
    val HELL: Map<String, Int> = mapOf(
        "background" to 0xF6F1E6, "foreground" to 0x1F1A12, "card" to 0xFBF8F0, "primary" to 0x7A4F08, "primaryForeground" to 0xFFF8E8,
        "secondary" to 0xEBE3D2, "muted" to 0xEBE3D2, "mutedForeground" to 0x5A5141, "accent" to 0xE3D9C3, "destructive" to 0xA63B25,
        "destructiveForeground" to 0xFFF6F2, "border" to 0xDDD3BD, "input" to 0x8C8068, "primaryText" to 0x7A4F08, "ok" to 0x4F6B2E,
        "text3" to 0x675D4B, "goldRand" to 0xC9A559,
    )

    // ---- Zustandsfarben ----
    const val OK_GRUEN = 0xFF5C8140.toInt() // Voreinstellung von LocalOk
    const val KARTENZEICHEN = 0xFFDDAA4B.toInt() // das Gold der Oberflaeche (Farbe primary dunkel); die Uhr behaelt GOLD (ClockGoldTest)

    // ---- Terminal-Vorschau ----
    const val TERMINAL_GRUND = 0xFF16181C.toInt()
    const val TERMINAL_TEXT = 0xFFE6E6E6.toInt()
    const val TERMINAL_LINK = 0xFF9CC4FF.toInt()

    // ---- Hintergruende ----
    const val BILD_HINTERGRUND_GRUND = 0xFF161513.toInt() // unter einem eigenen Bild als Chat-Hintergrund
    const val BILD_ABDUNKELN = 0.35f // Chat-Hintergrund aus Bild: damit Text darauf lesbar bleibt
    const val BILDSEITE_GRUND = 0xFF111111.toInt() // Grund der Bildvorschau, solange das Bild fehlt
    const val BILDSEITE_ABDUNKELN = 0.4f
    const val MUSTER_TINTE_DUNKEL = 0.07f
    const val MUSTER_TINTE_HELL = 0.08f

    // ---- Uhr ----
    const val UHR_VOLL = 0.8f // leerer Chat
    const val UHR_RUHIG = 0.21f // Chat mit Nachrichten; hatte 0,30: dort lag das Gold des Zifferblatts mit 4,01 bis 4,13:1 unter dem dritten Text (t3) und ein Zeiger ueber Gold bei 3,56:1; mit 0,21 und gedaempften Zeigern haelt auch die Ueberlagerung 4,5:1 (ClockStrengthTest); hinter dem Text zusaetzlich TEXT_SCHLEIER
    const val UHR_HELL_RUHIG = 0.8f // leise: Zeiger und hellste Teile (Unruhreif) eigens um diesen Faktor gedaempft, sie sind das Hellste der Uhr
    const val UHR_HELL_VOLL = 1f // mittel und kraeftig: keine Daempfung, der Text wird dort ueber Schleier und Blase geschuetzt
    const val UHR_MITTEL = 0.45f // Einstellung "Uhr hinter Nachrichten": mittel (besser sichtbar, halbtransparente Blasen)
    const val UHR_KRAEFTIG = 0.6f

    /** Schleier hinter Agententext: Bildschirmfarbe zu diesem Anteil ueber der Uhr (Uhr hinter Textzeilen auf 23 % = Schleier 77 %). */
    const val TEXT_SCHLEIER = 0.77f
    const val TEXT_SCHLEIER_MITTEL = 0.85f // je staerker die Uhr, desto dichter der Schleier hinter dem Text (ClockStrengthTest rechnet 4,5:1 nach)
    const val TEXT_SCHLEIER_KRAEFTIG = 0.90f

    // ---- Blasen und Nachrichten ----
    const val BLASE_DECKKRAFT = 1f // Blasen und Karten sind undurchsichtig und decken die Uhr ganz ab
    const val BLASE_MITTEL = 0.92f // eigene Blase bei Uhr mittel/kraeftig: die Uhr scheint ein wenig durch
    const val BLASE_KRAEFTIG = 0.85f
    const val BLASE_EIGEN_MISCHUNG = 0.30f // frueher: Akzent ueber der Flaeche; die eigene Blase ist jetzt die Farbe accent (s3)
    const val MARKIERUNG = 0.32f
    const val SUCHTREFFER = 0.30f
    const val SUCHTREFFER_AKTIV = 0.60f
    const val TAGESMARKE_DECKKRAFT = 1f
    const val NEBENTEXT = 0.8f // Zeit, Haken, Vorlesen in der Blase
    const val ZITATSTRICH = 0.6f
    const val UNGELESEN_LINIE = 0.5f
    const val ZEIGEN_BLITZ = 0.22f // "Im Chat zeigen": die Nachricht leuchtet kurz

    // ---- Toenungen (Akzent oder Text ueber der Flaeche) ----
    const val TOENUNG_08 = 0.08f
    const val TOENUNG_10 = 0.10f
    const val TOENUNG_12 = 0.12f
    const val TOENUNG_16 = 0.16f
    const val TOENUNG_18 = 0.18f
    const val GESPERRT_TEXT = 0.38f
    const val METER_SPUR = 0.22f

    // ---- Scheiben: Flaeche, durch die der Hintergrund gedaempft scheint (kein Glas, kein Weichzeichner) ----
    const val SCHEIBE_DICHT = 0.92f
    const val SCHEIBE_LEICHT = 0.6f
    const val SCHEIBE_ABDUNKELN_OBEN = 0.6f
    const val SCHEIBE_ABDUNKELN_UNTEN = 0.7f

    // ---- Radien in dp ----
    const val ECKE_METER = 2
    const val ECKE_MINI = 7
    const val ECKE_TASTE = 8
    const val ECKE_ZITAT = 7
    const val ECKE_CODE = 14
    const val ECKE_CHIP = 14
    const val ECKE_BANNER = 16
    const val ECKE_KARTE = 24
    const val ECKE_FELD = 16
    const val ECKE_GROSS = 16
    const val ECKE_BLASE = 22 // eigene Blase; die vierte Ecke ist ECKE_BLASE_SPITZE
    const val ECKE_SEITE = 28 // Dialoge
    const val ECKE_SCHWEBEKNOPF = 28
    const val ECKE_EINGABE = 26
    const val ECKE_KNOPF = 26 // Knoepfe der Karten (52 dp hoch = Vollrund)
    const val ECKE_BLASE_SPITZE = 6
    const val ECKE_SCHLEIER = 10 // Schleier hinter dem Text der Antworten
    const val ECKE_BILD = 20 // grosses Bild in der Vorschau
    const val ECKE_KACHEL_GROSS = 14 // Medienseite: grosse Kachel, Videokachel
    const val ECKE_KACHEL_KLEIN = 10 // kleine Kachel
    const val ECKE_VORSCHAU = 12 // Vorschaubild in der Liste
    const val ECKE_PDF_SEITE = 4 // erste Seite eines PDF in der Dateiliste
    const val ECKE_FILTER = 16 // Flaeche des gewaehlten Endungsfilters
    const val ECKE_MENUE = 22 // Ansichts-Menue
    const val ECKE_MENUEZEILE = 14 // Zeile im Ansichts-Menue

    // ---- Masse in dp, die mehrere Bildschirme teilen ----
    const val KNOPF_HOEHE = 56 // goldener Vollknopf (Weiter, Sitzung neu starten, Erneut verbinden)
    const val MEDIA_AUSWAHL_SCHLEIER = 0.35f // Medienseite: gewaehlte Kachel
    const val MEDIA_ZEILE_GEWAEHLT = 0.12f // Medienseite: gewaehlte Listenzeile
    const val MEDIA_KACHEL_GRUND = 0.08f // Medienseite: Grund hinter Bildern, solange sie laden
    const val MEDIA_MENUE_ABDUNKELN = 0.55f // Medienseite: alles hinter dem Ansichts-Menue wird um 55 % abgedunkelt
    const val MEDIA_SYMBOL_GRUND = 0.18f // Medienseite: Feld hinter dem Link-Symbol
    const val RAND_BLOCK = 16 // Seitenrand der Bloecke und Karten
    const val RAND_SEITE = 24 // Seitenrand der Listen und Koepfe

    // ---- Haarlinie und Schatten der Karte ----
    const val HAARLINIE_DP = 1f // Karte: Haarlinie in der Farbe line (nicht mehr Gold)
    const val KARTE_SCHATTEN_DP = 0f // keine Schatten

    // ---- Beschriftung ----
    const val SCHRIFT_KLEINSTE_SP = 14 // Nebenwerte (Zeit, Absender, Etikett, Zaehler) nie kleiner, in sp, damit sie mit der Systemschrift bis 200 % wachsen
    const val ETIKETT_LAUFWEITE_EM = 0.02f
    const val KICKER_LAUFWEITE_EM = 0.16f // GROSS gesetzte Etiketten (Kicker, Tagesmarke)

    // ---- Bewegungen (_BEWEGUNG, nur das Prinzip). Alles hier faellt weg bei "Animationen entfernen" (Systemeinstellung), beim Schalter "Einblend-Animationen" und, soweit nur Zierde, bei "Effekte reduzieren". ----
    const val DRUECK_SKALA = 0.97f // Knoepfe und Zeilen werden beim Druecken kleiner
    const val DRUECK_MS = 120
    const val SEITE_MS = 250 // Seitenwechsel, vorher 400; = NAV_MS und UiMotion.PAGE_MS, ein Test haelt sie gleich
    const val CHECK_FUELL_MS = 140 // Kaestchen: Gold-Fuellung
    const val CHECK_HAKEN_MS = 120 // danach zeichnet sich der Haken
    const val SENDEN_MS = 160 // Senden aktiv/inaktiv
    const val SENDEN_SKALA = 0.92f
    const val KARTE_MS = 240 // Karte erscheint: einblenden + von unten
    const val KARTE_VERSATZ_DP = 12
    const val BAND_EIN_MS = 200 // Ungelesen-Band
    const val BAND_AUS_MS = 300
    const val PUNKTE_MS = 1200 // "arbeitet": drei Punkte, Deckkraft reihum
    const val ZUSTAND_MS = 180 // Zustandstext blendet ueber
    const val MENUE_STAFFEL_MS = 30 // Menueeintraege nacheinander
    const val MENUE_STUFEN = 8 // ab dem Eintrag Nr. 8 kein weiterer Versatz
    const val MENUE_EIN_MS = 160 // ein Menueeintrag blendet in dieser Zeit ein
    const val MENUE_AUS_MS = 120 // ein Menue (mit Abdunkelung) blendet in dieser Zeit aus
    const val ATMEN_MS = 1600 // Ladeplatzhalter atmet
    const val ATMEN_TIEF = 0.55f // tiefste Deckkraft beim Atmen

    /** "arbeitet": Deckkraft des Punktes [i] (von 3) bei der Phase [phase] (0..1 des Laufs); Phase < 0 (Bewegung aus): alle gleich 0,7. Der Lichtfleck laeuft reihum, hinter ihm klingt er ab. */
    fun punktDeckkraft(i: Int, phase: Float): Float {
        if (phase < 0f) return 0.7f
        val d = ((phase - i / 3f) % 1f + 1f) % 1f
        return 0.35f + 0.65f * (if (d < 0.5f) 1f - d * 2f else 0f)
    }

    /** ARGB mit voller Deckkraft aus einem RGB-Wert (wie die Palette ihn liefert). */
    fun opak(rgb: Int): Int = 0xFF000000.toInt() or (rgb and 0xFFFFFF)
}
