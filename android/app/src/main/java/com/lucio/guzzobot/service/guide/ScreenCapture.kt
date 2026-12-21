package com.lucio.guzzobot.service.guide

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * Lo schermo, preso solo quando serve.
 *
 * Lo schermo virtuale resta acceso per tutta la sessione (Android non permette
 * di riaprirlo senza chiedere di nuovo il consenso), ma nessun fotogramma
 * esce dal telefono finché l'utente non fa una domanda: ci si limita a tenere
 * l'ultimo, e a copiarlo quando serve.
 */
class ScreenCapture(private val projection: MediaProjection) {

    private val thread = HandlerThread("guida-schermo").apply { start() }
    private val handler = Handler(thread.looper)
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null

    @Volatile
    private var latest: Image? = null
    private val lock = Any()

    var width = 0
        private set
    var height = 0
        private set

    /** Accende lo schermo virtuale alla misura del display, in pixel veri. */
    @SuppressLint("WrongConstant")
    fun start(width: Int, height: Int, dpi: Int) {
        this.width = width
        this.height = height
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        imageReader.setOnImageAvailableListener({ source ->
            val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            synchronized(lock) {
                latest?.close()
                latest = image
            }
        }, handler)
        reader = imageReader
        display = projection.createVirtualDisplay(
            "GUZZOBOT guida",
            width,
            height,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface,
            null,
            handler,
        )
    }

    /** Dopo una rotazione: stesso schermo virtuale, misura nuova. */
    fun resize(width: Int, height: Int, dpi: Int) {
        if (width == this.width && height == this.height) return
        val old = reader
        synchronized(lock) {
            latest?.close()
            latest = null
        }
        this.width = width
        this.height = height
        @SuppressLint("WrongConstant")
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        imageReader.setOnImageAvailableListener({ source ->
            val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            synchronized(lock) {
                latest?.close()
                latest = image
            }
        }, handler)
        reader = imageReader
        display?.resize(width, height, dpi)
        display?.surface = imageReader.surface
        old?.close()
    }

    /** L'ultimo fotogramma, copiato in una bitmap; null se non ne è ancora arrivato nessuno. */
    fun frame(): Bitmap? = synchronized(lock) {
        val image = latest ?: return null
        runCatching { toBitmap(image) }.getOrNull()
    }

    fun stop() {
        synchronized(lock) {
            latest?.close()
            latest = null
        }
        runCatching { display?.release() }
        runCatching { reader?.close() }
        display = null
        reader = null
        thread.quitSafely()
    }

    private fun toBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * image.width
        val padded = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888,
        )
        plane.buffer.rewind()
        padded.copyPixelsFromBuffer(plane.buffer)
        if (padded.width == image.width) return padded
        return Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
    }

    companion object {
        /**
         * Disegna sullo screenshot il numero di ogni elemento, in un angolo del
         * suo riquadro: così il modello lega l'elenco a quello che vede.
         */
        fun annotate(source: Bitmap, elements: List<com.lucio.guzzobot.data.guide.ScreenElement>): Bitmap {
            if (elements.isEmpty()) return source
            val bitmap = if (source.isMutable) source else source.copy(Bitmap.Config.ARGB_8888, true).also { source.recycle() }
            val canvas = android.graphics.Canvas(bitmap)
            val size = maxOf(16f, bitmap.width / 46f)
            val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.BLACK
                textSize = size
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val back = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(225, 182, 255, 41)
            }
            val outline = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(150, 182, 255, 41)
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = maxOf(1.5f, bitmap.width / 600f)
            }
            elements.forEach { e ->
                val left = e.left * bitmap.width
                val top = e.top * bitmap.height
                canvas.drawRect(left, top, e.right * bitmap.width, e.bottom * bitmap.height, outline)
                val label = e.id.toString()
                val w = text.measureText(label) + size * 0.5f
                val h = size * 1.15f
                canvas.drawRoundRect(left, top, left + w, top + h, size * 0.3f, size * 0.3f, back)
                canvas.drawText(label, left + size * 0.25f, top + size * 0.92f, text)
            }
            return bitmap
        }

        /** Abbastanza per leggere i testi dei pulsanti, senza pagare pixel inutili. */
        const val MAX_SIDE = 1280

        /** In JPEG e in data URL, come la vogliono le API compatibili con OpenAI. */
        fun dataUrl(bitmap: Bitmap): String {
            val scale = MAX_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                bitmap
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
            if (scaled !== bitmap) scaled.recycle()
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        /**
         * Le app che proteggono lo schermo (banche, password) arrivano nere:
         * meglio dirlo che descrivere il buio.
         */
        fun looksBlank(bitmap: Bitmap): Boolean {
            val stepX = (bitmap.width / 24).coerceAtLeast(1)
            val stepY = (bitmap.height / 48).coerceAtLeast(1)
            var bright = 0
            var total = 0
            // Barre di sistema escluse: quelle si vedono sempre, anche sopra un'app protetta.
            var y = bitmap.height / 10
            while (y < bitmap.height * 9 / 10) {
                var x = 0
                while (x < bitmap.width) {
                    val c = bitmap.getPixel(x, y)
                    val luma = (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF))
                    if (luma > 12) bright++
                    total++
                    x += stepX
                }
                y += stepY
            }
            return total > 0 && bright.toFloat() / total < 0.003f
        }
    }
}
