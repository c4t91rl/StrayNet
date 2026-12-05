package com.meow.straynet.ui

import com.meow.straynet.protocol.StatusCode

/**
 * The hidden "M.E.O.W. Protocol" Easter egg (spec section 7.4): swaps only the displayed text
 * layer for status labels into "cat language" — the 22-byte binary protocol underneath never
 * changes, only how StatusCode is rendered on screen.
 */
object CatLanguage {
    private val CAT_LABELS: Map<StatusCode, String> = mapOf(
        StatusCode.BEZPIECZNY to "Mruczy bezpiecznie",
        StatusCode.SOS_UWIEZIONY to "Miauczy spod gruzów",
        StatusCode.SOS_RANNY to "Syczy z bólu",
        StatusCode.POTRZEBNA_WODA_JEDZENIE to "Głodne miau",
        StatusCode.POTRZEBNE_LEKI to "Potrzebuje kociej apteczki",
        StatusCode.EWAKUACJA_W_TOKU to "Drepcze do nowej kuwety",
        StatusCode.ZAGINIONY_SZUKAM to "Szuka zgubionego kocięcia",
        StatusCode.ACK_ODEBRANO to "Mrugnięcie okiem: odebrano",
        StatusCode.PUNKT_WODA to "Miska z wodą",
        StatusCode.PUNKT_PRAD_LADOWANIE to "Ciepłe posłanie z prądem",
        StatusCode.PUNKT_MEDYCZNY to "Kocia przychodnia",
        StatusCode.SCHRON_OTWARTY to "Otwarty koci schron",
        StatusCode.DROGA_ZABLOKOWANA to "Zasypana kocia ścieżka",
        StatusCode.STREFA_NIEBEZPIECZNA to "Syczenie zagrożenia",
        StatusCode.OFFICIAL_ALERT to "Warczenie sztabu kryzysowego",
        StatusCode.PAIR_HELLO to "Nowy kot w stadzie",
    )

    fun label(statusCode: StatusCode, catModeOn: Boolean): String =
        if (catModeOn) CAT_LABELS[statusCode] ?: statusCode.name else statusCode.name
}
