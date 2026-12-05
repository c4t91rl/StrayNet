package com.example.straynet.model

enum class StatusCode(val code: Int, val labelPl: String, val category: Category) {
    BEZPIECZNY(0x0, "Jestem bezpieczny", Category.HUMAN),
    SOS_UWIEZIONY(0x1, "SOS: Uwięziony", Category.HUMAN),
    SOS_RANNY(0x2, "SOS: Ranny", Category.HUMAN),
    POTRZEBNA_WODA_JEDZENIE(0x3, "Potrzebna woda / jedzenie", Category.HUMAN),
    POTRZEBNE_LEKI(0x4, "Potrzebne leki", Category.HUMAN),
    EWAKUACJA_W_TOKU(0x5, "Ewakuacja w toku", Category.HUMAN),
    ZAGINIONY_SZUKAM(0x6, "Zaginiony - szukam", Category.HUMAN),
    ACK_ODEBRANO(0x7, "ACK Odebrano", Category.SYSTEM),
    PUNKT_WODA(0x8, "Punkt: Woda pitna", Category.POINT),
    PUNKT_PRAD_LADOWANIE(0x9, "Punkt: Prąd / Ładowanie", Category.POINT),
    PUNKT_MEDYCZNY(0xA, "Punkt: Medyczny", Category.POINT),
    SCHRON_OTWARTY(0xB, "Schron otwarty", Category.POINT),
    DROGA_ZABLOKOWANA(0xC, "Droga zablokowana", Category.HAZARD),
    STREFA_NIEBEZPIECZNA(0xD, "Strefa niebezpieczna", Category.HAZARD),
    OFFICIAL_ALERT(0xE, "Alert Służb", Category.OFFICIAL),
    PAIR_HELLO(0xF, "Pairing Hello", Category.SYSTEM);

    enum class Category {
        HUMAN,
        POINT,
        HAZARD,
        OFFICIAL,
        SYSTEM
    }

    companion object {
        fun fromCode(code: Int): StatusCode {
            return entries.find { it.code == (code and 0x0F) } ?: BEZPIECZNY
        }
    }
}
