package com.jornalforge.app.video

import android.content.Context
import android.graphics.*
import com.jornalforge.app.audio.MouthState
import com.jornalforge.app.model.NormalizedScene
import com.jornalforge.app.model.VideoAspect
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min
import kotlin.math.sin

class FrameRenderer(private val context: Context) {

    // Sequência editorial fixa e previsível de alto contraste por cena
    private val colorPalettes = listOf(
        ColorPalette(
            bgColor = Color.parseColor("#0D1B2A"),      // Azul-marinho jornalístico (base)
            accentColor = Color.parseColor("#FF3B30"),  // Vermelho vivo (destaque)
            backdropColor = Color.parseColor("#B8070D16")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#101D2C"),      // Azul-ardósia profundo
            accentColor = Color.parseColor("#00E5FF"),  // Ciano de contraste
            backdropColor = Color.parseColor("#B8081018")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#0B231D"),      // Verde-escuro editorial
            accentColor = Color.parseColor("#FFD60A"),  // Amarelo ouro de destaque
            backdropColor = Color.parseColor("#B8061410")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#240F14"),      // Vinho/bordô escuro
            accentColor = Color.parseColor("#FF9F0A"),  // Laranja forte de destaque
            backdropColor = Color.parseColor("#B814080B")
        )
    )

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val overlayScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9E07090D")
        style = Paint.Style.FILL
    }

    private val pixelBandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val textBackdropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val keywordHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val underlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        setShadowLayer(10f, 0f, 3f, Color.parseColor("#F2000000"))
    }

    private val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setShadowLayer(8f, 0f, 3f, Color.parseColor("#F2000000"))
    }

    private val captionNormalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setShadowLayer(7f, 0f, 2f, Color.parseColor("#F5000000"))
    }

    private val captionKeywordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setShadowLayer(8f, 0f, 2f, Color.parseColor("#F5000000"))
    }

    private val smoothBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private data class ColorPalette(
        val bgColor: Int,
        val accentColor: Int,
        val backdropColor: Int
    )

    fun renderAndSaveFrame(
        videoTitle: String,
        scene: NormalizedScene,
        localTime: Double,
        sceneDuration: Double,
        mouthState: MouthState,
        aspect: VideoAspect,
        outputFile: File,
        sceneImagePath: String? = null
    ) {
        val width = aspect.width
        val height = aspect.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        var sceneBitmap: Bitmap? = null

        try {
            val safeDuration = sceneDuration.coerceAtLeast(0.1)
            val progress = (localTime / safeDuration).coerceIn(0.0, 1.0)
            val frameStep = ((localTime * 4.0).toInt()).coerceAtLeast(0)
            val stepPhase = frameStep % 3 // Ciclo de 3 passos inspirado na variação quadro a quadro

            val allWords = scene.narration.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val captionProgress = min(1.0, progress + 0.10)
            val revealedCount = if (allWords.isEmpty()) 0 else {
                (allWords.size * captionProgress).toInt().coerceIn(1, allWords.size)
            }
            val visibleWords = if (allWords.isEmpty()) emptyList() else allWords.subList(0, revealedCount)

            val normalizedKeywords = scene.keywords
                .map { cleanPunctuation(it).lowercase() }
                .filter { it.isNotEmpty() }

            val hasKeywordInCurrentStretch = visibleWords.any { word ->
                val cleaned = cleanPunctuation(word).lowercase()
                normalizedKeywords.any { kw ->
                    cleaned == kw || (kw.length > 3 && cleaned.contains(kw))
                }
            }

            val isAttentionSegment = hasKeywordInCurrentStretch ||
                scene.textRate.equals("high", ignoreCase = true) ||
                progress <= 0.22 ||
                (progress in 0.45..0.68)

            // Padrão previsível por número de cena (evita cores aleatórias por hash)
            val palette = resolveConsistentPalette(scene, isAttentionSegment)
            bgPaint.color = palette.bgColor
            underlinePaint.color = palette.accentColor
            textBackdropPaint.color = palette.backdropColor
            captionKeywordPaint.color = palette.accentColor
            keywordHighlightPaint.color = Color.argb(
                if (stepPhase == 2) 95 else 68,
                Color.red(palette.accentColor),
                Color.green(palette.accentColor),
                Color.blue(palette.accentColor)
            )

            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            // Faixas geométricas discretas em grade de pixel para dar profundidade sem depender de rede
            drawSteppedPixelGridAccent(
                canvas = canvas,
                width = width,
                height = height,
                accentColor = palette.accentColor,
                stepPhase = stepPhase,
                sceneNumber = scene.sceneNumber
            )

            if (!sceneImagePath.isNullOrBlank()) {
                sceneBitmap = runCatching { BitmapFactory.decodeFile(sceneImagePath) }.getOrNull()
                if (sceneBitmap != null) {
                    drawTopicBackground(canvas, sceneBitmap, width, height, localTime)
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayScrimPaint)
                }
            }

            val safeMarginX = width * 0.025f
            val safeMarginY = height * 0.025f
            val safeWidth = width * 0.95f

            val titleBottomY = drawTopTitle(canvas, videoTitle, width, height, safeMarginY, safeWidth)

            if (aspect == VideoAspect.HORIZONTAL_16_9) {
                val textAreaWidth = safeWidth * 0.86f
                val centeredLeft = safeMarginX + ((safeWidth - textAreaWidth) / 2f)

                drawTextBackdrop(
                    canvas = canvas,
                    left = centeredLeft - 18f,
                    top = titleBottomY + 12f,
                    right = centeredLeft + textAreaWidth + 18f,
                    bottom = height - safeMarginY
                )

                val headlineY = drawHeadline(
                    canvas = canvas,
                    text = scene.onScreenText,
                    textRate = scene.textRate,
                    isAttentionSegment = isAttentionSegment,
                    areaLeft = centeredLeft,
                    areaWidth = textAreaWidth,
                    topY = titleBottomY + 38f,
                    centerHorizontal = true
                )

                drawProgressiveCaption(
                    canvas = canvas,
                    visibleWords = visibleWords,
                    normalizedKeywords = normalizedKeywords,
                    isAttentionSegment = isAttentionSegment,
                    areaLeft = centeredLeft,
                    areaWidth = textAreaWidth,
                    topY = headlineY + 42f,
                    maxVisibleLines = 6,
                    fontSize = 54f,
                    stepPhase = stepPhase
                )
            } else {
                val textAreaLeft = safeMarginX
                val textAreaWidth = safeWidth

                val headlineY = drawHeadline(
                    canvas = canvas,
                    text = scene.onScreenText,
                    textRate = scene.textRate,
                    isAttentionSegment = isAttentionSegment,
                    areaLeft = textAreaLeft,
                    areaWidth = textAreaWidth,
                    topY = titleBottomY + 34f,
                    centerHorizontal = true
                )

                val captionTop = maxOf(headlineY + 32f, height * 0.44f)
                drawTextBackdrop(
                    canvas = canvas,
                    left = textAreaLeft - 14f,
                    top = captionTop - 10f,
                    right = textAreaLeft + textAreaWidth + 14f,
                    bottom = height - safeMarginY
                )

                drawProgressiveCaption(
                    canvas = canvas,
                    visibleWords = visibleWords,
                    normalizedKeywords = normalizedKeywords,
                    isAttentionSegment = isAttentionSegment,
                    areaLeft = textAreaLeft,
                    areaWidth = textAreaWidth,
                    topY = captionTop,
                    maxVisibleLines = 8,
                    fontSize = 52f,
                    stepPhase = stepPhase
                )
            }

            FileOutputStream(outputFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
        } finally {
            sceneBitmap?.recycle()
            bitmap.recycle()
        }
    }

    private fun drawSteppedPixelGridAccent(
        canvas: Canvas,
        width: Int,
        height: Int,
        accentColor: Int,
        stepPhase: Int,
        sceneNumber: Int
    ) {
        val block = 24f
        val shiftX = when (stepPhase) {
            0 -> -block
            1 -> 0f
            else -> block
        } + ((sceneNumber % 3) - 1) * block

        pixelBandPaint.color = Color.argb(
            if (stepPhase == 2) 34 else 20,
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor)
        )

        val baseY = height * 0.28f
        canvas.drawRect(shiftX, baseY, shiftX + block * 5f, baseY + block, pixelBandPaint)
        canvas.drawRect(width - block * 6f - shiftX, baseY + block * 4f, width - shiftX, baseY + block * 5f, pixelBandPaint)
    }

    private fun resolveConsistentPalette(
        scene: NormalizedScene,
        isAttentionSegment: Boolean
    ): ColorPalette {
        val sceneIndex = ((scene.sceneNumber.coerceAtLeast(1) - 1) / 2) % colorPalettes.size
        val highlightShift = if (isAttentionSegment && scene.textRate.equals("high", ignoreCase = true)) 1 else 0
        return colorPalettes[(sceneIndex + highlightShift) % colorPalettes.size]
    }

    private fun drawTopTitle(
        canvas: Canvas,
        title: String,
        screenWidth: Int,
        screenHeight: Int,
        safeMarginY: Float,
        safeWidth: Float
    ): Float {
        var fontSize = if (screenWidth > screenHeight) 62f else 56f
        titlePaint.textSize = fontSize
        var lines = wrapWordsIntoLines(title.uppercase(), titlePaint, safeWidth)

        while (lines.size > 2 && fontSize > 30f) {
            fontSize -= 2f
            titlePaint.textSize = fontSize
            lines = wrapWordsIntoLines(title.uppercase(), titlePaint, safeWidth)
        }

        val centerX = screenWidth / 2f
        var currentY = safeMarginY + fontSize + 12f
        var maxLineW = 0f

        for (line in lines) {
            canvas.drawText(line, centerX, currentY, titlePaint)
            val w = titlePaint.measureText(line)
            if (w > maxLineW) maxLineW = w
            currentY += fontSize * 1.22f
        }

        val underlineTop = currentY - (fontSize * 0.72f)
        val halfW = (maxLineW / 2f).coerceAtLeast(220f)
        canvas.drawRect(centerX - halfW, underlineTop, centerX + halfW, underlineTop + 8f, underlinePaint)

        return underlineTop + 22f
    }

    private fun drawHeadline(
        canvas: Canvas,
        text: String,
        textRate: String,
        isAttentionSegment: Boolean,
        areaLeft: Float,
        areaWidth: Float,
        topY: Float,
        centerHorizontal: Boolean
    ): Float {
        val boost = if (isAttentionSegment) 5f else 0f
        val baseSize = (if (textRate.equals("high", ignoreCase = true)) 58f else 48f) + boost
        headlinePaint.textSize = baseSize
        headlinePaint.textAlign = if (centerHorizontal) Paint.Align.CENTER else Paint.Align.LEFT

        val lines = wrapWordsIntoLines(text.uppercase(), headlinePaint, areaWidth)
        var currentY = topY + baseSize
        val drawX = if (centerHorizontal) areaLeft + (areaWidth / 2f) else areaLeft

        for (line in lines) {
            canvas.drawText(line, drawX, currentY, headlinePaint)
            currentY += baseSize * 1.22f
        }
        return currentY
    }

    private fun drawProgressiveCaption(
        canvas: Canvas,
        visibleWords: List<String>,
        normalizedKeywords: List<String>,
        isAttentionSegment: Boolean,
        areaLeft: Float,
        areaWidth: Float,
        topY: Float,
        maxVisibleLines: Int,
        fontSize: Float,
        stepPhase: Int
    ) {
        if (visibleWords.isEmpty()) return

        val effectiveSize = if (isAttentionSegment) fontSize + 3f else fontSize
        captionNormalPaint.textSize = effectiveSize
        captionKeywordPaint.textSize = effectiveSize
        val spaceWidth = captionNormalPaint.measureText(" ")

        val lines = mutableListOf<MutableList<String>>()
        var currentLine = mutableListOf<String>()
        var currentLineWidth = 0f

        for (word in visibleWords) {
            val wordWidth = captionNormalPaint.measureText(word)
            val addedWidth = if (currentLine.isEmpty()) wordWidth else spaceWidth + wordWidth
            if (currentLine.isNotEmpty() && currentLineWidth + addedWidth > areaWidth) {
                lines.add(currentLine)
                currentLine = mutableListOf(word)
                currentLineWidth = wordWidth
            } else {
                currentLine.add(word)
                currentLineWidth += addedWidth
            }
        }
        if (currentLine.isNotEmpty()) {
            lines.add(currentLine)
        }

        val slidingWindowLines = if (lines.size > maxVisibleLines) {
            lines.subList(lines.size - maxVisibleLines, lines.size)
        } else {
            lines
        }

        var currentY = topY + effectiveSize
        for (lineWords in slidingWindowLines) {
            val lineString = lineWords.joinToString(" ")
            val totalLineWidth = captionNormalPaint.measureText(lineString)
            var wordX = areaLeft + ((areaWidth - totalLineWidth) / 2f).coerceAtLeast(0f)

            for (word in lineWords) {
                val cleanedWord = cleanPunctuation(word).lowercase()
                val isKeyword = normalizedKeywords.any { kw ->
                    cleanedWord == kw || (kw.length > 3 && cleanedWord.contains(kw))
                }
                val wordWidth = captionNormalPaint.measureText(word)

                if (isKeyword) {
                    val pulsePad = if (stepPhase == 2) 9f else 7f
                    canvas.drawRoundRect(
                        RectF(
                            wordX - pulsePad,
                            currentY - effectiveSize * 0.88f,
                            wordX + wordWidth + pulsePad,
                            currentY + 11f
                        ),
                        12f,
                        12f,
                        keywordHighlightPaint
                    )
                }

                val paintToUse = if (isKeyword) captionKeywordPaint else captionNormalPaint
                canvas.drawText(word, wordX, currentY, paintToUse)
                wordX += wordWidth + spaceWidth
            }
            currentY += effectiveSize * 1.32f
        }
    }

    private fun drawTextBackdrop(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float
    ) {
        if (right <= left || bottom <= top) return
        canvas.drawRoundRect(RectF(left, top, right, bottom), 20f, 20f, textBackdropPaint)
    }

    private fun drawTopicBackground(
        canvas: Canvas,
        topicBitmap: Bitmap,
        screenWidth: Int,
        screenHeight: Int,
        localTime: Double
    ) {
        val scale = maxOf(
            screenWidth.toFloat() / topicBitmap.width.toFloat(),
            screenHeight.toFloat() / topicBitmap.height.toFloat()
        ) * (1.03f + 0.02f * sin(localTime * 0.8).toFloat())

        val drawW = topicBitmap.width * scale
        val drawH = topicBitmap.height * scale
        val left = (screenWidth - drawW) / 2f
        val top = (screenHeight - drawH) / 2f

        canvas.drawBitmap(topicBitmap, null, RectF(left, top, left + drawW, top + drawH), smoothBitmapPaint)
    }

    private fun wrapWordsIntoLines(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.trim().split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var currentLine = ""
        for (word in words) {
            val testLine = if (currentLine.isEmpty()) word else "$currentLine $word"
            if (paint.measureText(testLine) <= maxWidth) {
                currentLine = testLine
            } else {
                if (currentLine.isNotEmpty()) lines.add(currentLine)
                currentLine = word
            }
        }
        if (currentLine.isNotEmpty()) lines.add(currentLine)
        return lines
    }

    private fun cleanPunctuation(input: String): String {
        return input.replace(Regex("[^\\p{L}\\p{N}]"), "")
    }
}
