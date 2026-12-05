package com.example.straynet.util

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import java.net.URLDecoder
import java.net.URLEncoder

object QrCodeUtils {

    fun generatePairingUri(kHex: String, signer1: Int, name: String): String {
        val encodedName = URLEncoder.encode(name, "UTF-8")
        val signerHex = "%04X".format(signer1)
        return "straynet://pair?k=$kHex&id=$signerHex&name=$encodedName"
    }

    data class ParsedPairing(
        val familyKeyHex: String,
        val signer1: Int,
        val name: String
    )

    fun parsePairingUri(uriString: String): ParsedPairing? {
        try {
            val uri = Uri.parse(uriString)
            if (uri.scheme != "straynet" || uri.host != "pair") return null

            val kHex = uri.getQueryParameter("k") ?: return null
            val idHex = uri.getQueryParameter("id") ?: return null
            val encodedName = uri.getQueryParameter("name") ?: "Nieznany"

            val signer1 = idHex.toInt(16)
            val name = URLDecoder.decode(encodedName, "UTF-8")

            return ParsedPairing(kHex, signer1, name)
        } catch (_: Exception) {
            return null
        }
    }

    fun generateQrBitmap(content: String, size: Int = 512): Bitmap {
        val writer = QRCodeWriter()
        val bitMatrix: BitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, size, size)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(x, y, if (bitMatrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        return bmp
    }
}
