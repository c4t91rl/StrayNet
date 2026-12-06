package com.meow.straynet.ui.pairing

import android.graphics.Bitmap
import android.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.mesh.QrPairingUri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ScanOutcome {
    data class Added(val displayName: String) : ScanOutcome
    data object InvalidCode : ScanOutcome
    /** Scanning this code would silently replace the current K_rodzina and cut off everyone
     * already paired — ask the user to confirm first instead of just doing it (see
     * StrayNetApplication.wouldReplaceFamilyKey). */
    data class ConfirmOverwrite(val payload: QrPairingUri.PairingPayload) : ScanOutcome
}

class PairingViewModel(private val app: StrayNetApplication) : ViewModel() {

    private val _myQrBitmap = MutableStateFlow<Bitmap?>(null)
    val myQrBitmap: StateFlow<Bitmap?> = _myQrBitmap.asStateFlow()

    private val _scanOutcome = MutableStateFlow<ScanOutcome?>(null)
    val scanOutcome: StateFlow<ScanOutcome?> = _scanOutcome.asStateFlow()

    /** "Twoje imię": shown to every contact who scans this device's QR code — used to default
     * to the literal word "Ja" ("Me") when nobody ever set a real one here. */
    val myDisplayName: StateFlow<String> = app.deviceIdentityRepository.displayName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** Short hex fingerprint of the current family key, so two phones can compare out loud and
     * confirm "tak, mamy ten sam klucz rodzinny" without ever showing the actual secret. */
    private val _familyKeyFingerprint = MutableStateFlow("")
    val familyKeyFingerprint: StateFlow<String> = _familyKeyFingerprint.asStateFlow()

    init {
        viewModelScope.launch { regenerateMyQrCode() }
    }

    fun setMyDisplayName(name: String) {
        viewModelScope.launch {
            app.deviceIdentityRepository.setDisplayName(name)
            regenerateMyQrCode()
        }
    }

    private suspend fun regenerateMyQrCode() {
        val identity = app.deviceIdentityRepository.ensureDeviceIdentity()
        val family = app.deviceIdentityRepository.ensureFamilyKey()
        val name = app.deviceIdentityRepository.displayName.first()
        val dmKeyPair = app.deviceIdentityRepository.ensureDmKeyPair()
        val uri = QrPairingUri.build(family.kFamily, identity.signer1, name, dmPublicKey = dmKeyPair.publicKey)
        _myQrBitmap.value = renderQrBitmap(uri)
        _familyKeyFingerprint.value = app.deviceIdentityRepository.familyKeyFingerprint()
    }

    private fun renderQrBitmap(content: String, sizePx: Int = 512): Bitmap {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bitmap.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        return bitmap
    }

    /** Called with the raw string decoded from the scanned QR code. */
    fun onQrScanned(rawContent: String) {
        viewModelScope.launch {
            val payload = QrPairingUri.parse(rawContent)
            if (payload == null) {
                _scanOutcome.value = ScanOutcome.InvalidCode
                return@launch
            }
            if (app.wouldReplaceFamilyKey(payload)) {
                _scanOutcome.value = ScanOutcome.ConfirmOverwrite(payload)
                return@launch
            }
            app.handlePairingPayload(payload)
            regenerateMyQrCode() // our own QR now encodes the (possibly new) shared family key.
            _scanOutcome.value = ScanOutcome.Added(payload.displayName)
        }
    }

    /** User confirmed they really do want to switch to this new family's key (see
     * [ScanOutcome.ConfirmOverwrite]), cutting off anyone previously paired. */
    fun confirmOverwriteAndPair(payload: QrPairingUri.PairingPayload) {
        viewModelScope.launch {
            app.handlePairingPayload(payload)
            regenerateMyQrCode()
            _scanOutcome.value = ScanOutcome.Added(payload.displayName)
        }
    }

    fun consumeScanOutcome() {
        _scanOutcome.value = null
    }

    companion object {
        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { PairingViewModel(app) }
        }
    }
}
