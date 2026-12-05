package com.example.straynet.ui

object MeowTranslator {

    private val translations = mapOf(
        "StrayNet - Zero-Internet Mesh" to "M.E.O.W. Net - Kocia Tarcza 🐾",
        "Tarcza Aktywna" to "Kocia Tarcza: Mruczy Głośno 🐈",
        "Jestem bezpieczny" to "Mruczę bezpiecznie 🐾",
        "SOS: Uwięziony" to "Syczenie: Uwięziony kotek! 😿",
        "SOS: Ranny" to "Syczenie: Ranny kotek! 😿",
        "Potrzebna woda / jedzenie" to "Potrzebna miska wody i karmy 🥣",
        "Potrzebne leki" to "Potrzebna kocimiętka i leki 🌿",
        "Ewakuacja w toku" to "Koci trucht: Ewakuacja 🐾",
        "Zaginiony - szukam" to "Szukam zagubionego kotka 🔍",
        "Wysłano w sieć" to "Wysłano mruczenie w sieć 📡",
        "Odebrane przez" to "Złapane pazurkiem przez 🐾",
        "Droga zablokowana" to "Zły pies na drodze! 🐕‍🦺",
        "Strefa niebezpieczna" to "Grom i burza w okolicy ⚡",
        "Radar SAR" to "Radar Węchowy KOTA 🐱",
        "Schron otwarty" to "Ciepły karton otwarty 📦"
    )

    fun translate(text: String, isMeowActive: Boolean): String {
        if (!isMeowActive) return text
        return translations[text] ?: "$text 🐾"
    }
}
