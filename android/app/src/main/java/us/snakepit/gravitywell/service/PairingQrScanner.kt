package us.snakepit.gravitywell.service

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/**
 * Launches Google Play Services' zero-permission QR code scanner when available.
 * If Play Services scanning is unavailable or fails, callers should offer the
 * manual "Paste pairing link" fallback (or scanning via the system camera app,
 * which invokes the `gravitywell://pair` intent filter directly).
 */
object PairingQrScanner {

    fun scanQrCode(
        context: Context,
        onScanned: (String) -> Unit,
        onCanceled: () -> Unit = {},
        onUnavailableOrError: (String) -> Unit,
    ) {
        try {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAutoZoom()
                .build()
            val scanner = GmsBarcodeScanning.getClient(context, options)
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue?.trim().orEmpty()
                    if (raw.isNotEmpty()) {
                        onScanned(raw)
                    } else {
                        onUnavailableOrError("Scanned QR code was empty.")
                    }
                }
                .addOnCanceledListener {
                    onCanceled()
                }
                .addOnFailureListener { err ->
                    onUnavailableOrError(
                        err.message?.ifBlank { null }
                            ?: "QR scanner is unavailable on this device. Paste the pairing link or scan with your camera app.",
                    )
                }
        } catch (t: Throwable) {
            onUnavailableOrError(
                t.message?.ifBlank { null }
                    ?: "QR scanner is unavailable on this device. Paste the pairing link or scan with your camera app.",
            )
        }
    }
}
