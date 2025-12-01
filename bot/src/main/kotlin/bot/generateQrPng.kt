package bot

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

fun generateQrPng(text: String): File {
    val size = 400
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, // средний уровень
        EncodeHintType.MARGIN to 1
    )

    val writer = QRCodeWriter()
    val bitMatrix = writer.encode(text, BarcodeFormat.QR_CODE, size, size, hints)

    val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
    val graphics = image.createGraphics()

    // белый фон
    graphics.color = java.awt.Color.WHITE
    graphics.fillRect(0, 0, size, size)

    // чёрные квадратики
    graphics.color = java.awt.Color.BLACK
    for (x in 0 until size) {
        for (y in 0 until size) {
            if (bitMatrix[x, y]) {
                graphics.fillRect(x, y, 1, 1)
            }
        }
    }
    graphics.dispose()

    val file = File.createTempFile("class_budget_qr_", ".png")
    ImageIO.write(image, "png", file)
    return file
}
