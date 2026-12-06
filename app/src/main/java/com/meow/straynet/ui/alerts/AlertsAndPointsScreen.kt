package com.meow.straynet.ui.alerts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meow.straynet.data.db.PointOfInterestEntity
import com.meow.straynet.protocol.GpsLocationCodec
import com.meow.straynet.protocol.StatusCode
import com.meow.straynet.ui.CatLanguage
import com.meow.straynet.ui.rememberApp
import com.meow.straynet.ui.theme.SafeGreen

@Composable
fun AlertsAndPointsScreen() {
    val app = rememberApp()
    val viewModel: AlertsViewModel = viewModel(factory = AlertsViewModel.factory(app))

    val officialAlerts by viewModel.officialAlerts.collectAsStateWithLifecycle()
    val points by viewModel.points.collectAsStateWithLifecycle()
    val anchorNames by viewModel.anchorNames.collectAsStateWithLifecycle()
    val textMessages by viewModel.textMessages.collectAsStateWithLifecycle()
    val catModeOn by viewModel.meowProtocolUnlocked.collectAsStateWithLifecycle()
    val reportFeedback by viewModel.reportFeedback.collectAsStateWithLifecycle()
    val ownSigner1 by viewModel.ownSigner1.collectAsStateWithLifecycle()

    LazyColumn(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Dodaj punkt jednym kliknięciem", style = MaterialTheme.typography.titleMedium) }
        item {
            Text(
                "Punkt to krótkie zgłoszenie rozgłaszane w sieci mesh (tak samo jak status rodziny) — " +
                    "widzą je wszystkie telefony w zasięgu i wygasa samo po kilku godzinach (TTL), bez potrzeby ręcznego usuwania.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { viewModel.reportPoint(StatusCode.PUNKT_WODA) }, label = { Text("Woda") })
                AssistChip(onClick = { viewModel.reportPoint(StatusCode.PUNKT_PRAD_LADOWANIE) }, label = { Text("Prąd/Ładowanie") })
                AssistChip(onClick = { viewModel.reportPoint(StatusCode.PUNKT_MEDYCZNY) }, label = { Text("Medyczny") })
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { viewModel.reportPoint(StatusCode.SCHRON_OTWARTY) }, label = { Text("Schron") })
                AssistChip(onClick = { viewModel.reportPoint(StatusCode.DROGA_ZABLOKOWANA) }, label = { Text("Blokada drogi") })
                AssistChip(onClick = { viewModel.reportPoint(StatusCode.STREFA_NIEBEZPIECZNA) }, label = { Text("Strefa niebezpieczna") })
            }
        }
        reportFeedback?.let { message ->
            item { Text(message, color = SafeGreen, style = MaterialTheme.typography.bodySmall) }
        }

        item { Text("Wiadomości", style = MaterialTheme.typography.titleMedium) }
        if (textMessages.isEmpty()) {
            item { Text("Brak odebranych wiadomości tekstowych.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(textMessages, key = { it.id }) { message ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(message.textContent ?: "")
                    Text(
                        "Od: %04x · %d min temu · %d skoków".format(
                            message.signer1, ageMinutes(message.receivedAtEpochMillis), message.hopCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        item { Text("Komunikaty sztabu kryzysowego", style = MaterialTheme.typography.titleMedium) }
        items(officialAlerts) { alert ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row {
                        Icon(Icons.Filled.Verified, contentDescription = null, tint = SafeGreen)
                        Text(" ZWERYFIKOWANO: SZTAB KRYZYSOWY")
                    }
                    Text(
                        "Status: " + runCatching {
                            CatLanguage.label(StatusCode.fromNibble(alert.statusCode), catModeOn)
                        }.getOrDefault("?")
                    )
                    // Spec extension (wire format has no spare bytes for free text in the 22B
                    // status header): a companion Fragment Carousel may attach real alert content
                    // here, decoded/verified via the public OfficialTextKey — see MeshController.
                    alert.textContent?.let { text -> Text(text, style = MaterialTheme.typography.bodyMedium) }
                    Text(
                        "%d min temu · %d skoków".format(ageMinutes(alert.receivedAtEpochMillis), alert.hopCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item { Text("Punkty i zagrożenia", style = MaterialTheme.typography.titleMedium) }
        if (points.isEmpty()) {
            item { Text("Brak aktywnych punktów/zagrożeń w zasięgu.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        // Spec extension ("przydałoby się agregować jakoś te zgłoszenia, ale zakres był za
        // ciasny — 3 kroki i robi się nowy punkt"): grouping used to key directly off
        // pointLocationLabel's displayed GPS precision (4 decimal places, ~11m) — ordinary GPS
        // fix jitter (tens of meters even standing still) changed that label between reports, so
        // the "same" shelter kept splitting into separate cards. pointGroupKey below buckets GPS
        // points onto a much coarser ~110m grid purely for grouping, independent of the precise
        // label still shown to the user.
        val grouped = points.groupBy { it.label to pointGroupKey(it) }
        items(grouped.entries.toList(), key = { (key, group) -> key.first + "@" + key.second + "@" + group.size }) { (key, group) ->
            val (label, _) = key
            val newest = group.maxBy { it.reportedAtEpochMillis }
            val locationLabel = pointLocationLabel(newest, anchorNames)
            val ownReportInGroup = ownSigner1?.let { own -> group.find { it.reporterSigner1 == own } }
            val maxHop = group.maxOf { it.hopCount }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            runCatching { CatLanguage.label(StatusCode.valueOf(label), catModeOn) }.getOrDefault(label) +
                                if (group.size > 1) " ×${group.size}" else "",
                        )
                        if (ownReportInGroup != null) {
                            TextButton(onClick = { viewModel.resolvePoint(ownReportInGroup.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                                Text("Usuń moje")
                            }
                        }
                    }
                    Text("Lokalizacja: $locationLabel")
                    Text(
                        "Zgłoszone przez: %d os.%s · najświeższe %d min temu · maks. %d skoków".format(
                            group.distinctBy { it.reporterSigner1 }.size,
                            if (ownReportInGroup != null) " (w tym Ty)" else "",
                            ageMinutes(newest.reportedAtEpochMillis),
                            maxHop,
                        )
                    )
                    Text(
                        "Wygasa automatycznie za ${expiresInMinutes(group.maxOf { it.expiresAtEpochMillis })} min",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Coarse (~110m grid) grouping bucket for aggregating repeat reports of what is really the same
 * real-world point — deliberately much coarser than [pointLocationLabel]'s displayed precision so
 * normal GPS jitter or walking a few steps between two reports of the same shelter/hazard doesn't
 * create a spurious second card. Anchor_Hash points are already exact/stable, so they group by
 * the hash itself with no bucketing needed. */
private fun pointGroupKey(point: PointOfInterestEntity): String {
    val lat = point.deltaLat
    val lon = point.deltaLon
    if (lat != null && lon != null) {
        val (latitude, longitude) = GpsLocationCodec.decodeDelta(GpsLocationCodec.Delta(lat, lon))
        val bucketLat = kotlin.math.floor(latitude / GROUPING_GRID_DEGREES).toLong()
        val bucketLon = kotlin.math.floor(longitude / GROUPING_GRID_DEGREES).toLong()
        return "gps:$bucketLat:$bucketLon"
    }
    val hash = point.anchorHash
    if (hash != null && hash != 0L) return "anchor:$hash"
    return "none"
}

private const val GROUPING_GRID_DEGREES = 0.001 // ~110m at the equator

/** Spec 6.1/6.2: a reported point's location, either a named offline Anchor_Hash or decoded GPS. */
private fun pointLocationLabel(point: PointOfInterestEntity, anchorNames: Map<Long, String>): String {
    val lat = point.deltaLat
    val lon = point.deltaLon
    if (lat != null && lon != null) {
        val (latitude, longitude) = GpsLocationCodec.decodeDelta(GpsLocationCodec.Delta(lat, lon))
        return "%.4f, %.4f (GPS)".format(latitude, longitude)
    }
    val hash = point.anchorHash
    if (hash != null && hash != 0L) {
        return anchorNames[hash] ?: "Węzeł %08x".format(hash)
    }
    return "Brak danych"
}

private fun ageMinutes(epochMillis: Long): Long =
    ((System.currentTimeMillis() - epochMillis) / 60_000L).coerceAtLeast(0)

private fun expiresInMinutes(expiresAtEpochMillis: Long): Long =
    ((expiresAtEpochMillis - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0)
