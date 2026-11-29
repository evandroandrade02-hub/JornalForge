package com.jornalforge.app.video

import android.content.Context
import android.graphics.*
import com.jornalforge.app.R
import com.jornalforge.app.audio.MouthState
import com.jornalforge.app.model.NormalizedScene
import com.jornalforge.app.model.VideoAspect
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

class FrameRenderer(private val context: Context) {

    private val bitmapClosed: Bitmap? = loadDrawableBitmap(R.drawable.reporter_closed)
    private val bitmapOpen: Bitmap? = loadDrawableBitmap(R.drawable.reporter_open)
    private val bitmapO: Bitmap? = loadDrawableBitmap(R.drawable.reporter_o)

    // Paletas de alto contraste que alternam automaticamente ao longo do roteiro e dos trechos
    private val colorPalettes = listOf(
        ColorPalette(
            bgColor = Color.parseColor("#0D1B2A"),      // Azul-marinho profundo
            accentColor = Color.parseColor("#FF3B30"),  // Vermelho vivo em destaque
            backdropColor = Color.parseColor("#B3070D16")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#1D1128"),      // Roxo escuro editorial
            accentColor = Color.parseColor("#00E5FF"),  // Ciano vibrante em destaque
            backdropColor = Color.parseColor("#B30E0814")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#0B231D"),      // Verde-escuro de alto contraste
            accentColor = Color.parseColor("#FFD60A"),  // Amarelo ouro em destaque
            backdropColor = Color.parseColor("#B3061410")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#240F14"),      // Bordô/vinho escuro
            accentColor = Color.parseColor("#FF9F0A"),  // Laranja forte em destaque
            backdropColor = Color.parseColor("#B314080B")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#101D2C"),      // Azul-ardósia escuro
            accentColor = Color.parseColor("#30D158"),  // Verde-neon suave em destaque
            backdropColor = Color.parseColor("#B3081018")
        )
    )

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val overlayScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A607090D")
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

    private val avatarFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }

    private data class ColorPalette(
        val bgColor: Int,
        val accentColor: Int,
        val backdropColor: Int
    )

    /**
     * Renderiza um único frame em memória e salva imediatamente em disco,
     * reciclando o Bitmap para nunca estourar a RAM.
     */
    fun renderAndSaveFrame(
        videoTitle: String,
        scene: NormalizedScene,
        localTime: Double,
        sceneDuration: Double,
        mouthState: MouthState,
        aspect: VideoAspect,
        outputFile: File
    ) {
        val width = aspect.width
        val height = aspect.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val safeDuration = sceneDuration.coerceAtLeast(0.1)
        val progress = (localTime / safeDuration).coerceIn(0.0, 1.0)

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

        // Trechos específicos automáticos para prender a atenção
        val isAttentionSegment = hasKeywordInCurrentStretch ||
            scene.textRate.equals("high", ignoreCase = true) ||
            progress <= 0.22 ||
            (progress in 0.45..0.68)

        // Troca automática de paleta de cores de alto contraste conforme cena, trecho e avanço
        val palette = resolvePaletteForSegment(scene, progress, isAttentionSegment)
        bgPaint.color = palette.bgColor
        underlinePaint.color = palette.accentColor
        textBackdropPaint.color = palette.backdropColor
        captionKeywordPaint.color = palette.accentColor
        keywordHighlightPaint.color = Color.argb(
            65,
            Color.red(palette.accentColor),
            Color.green(palette.accentColor),
            Color.blue(palette.accentColor)
        )
        avatarFramePaint.color = Color.argb(
            120,
            Color.red(palette.accentColor),
            Color.green(palette.accentColor),
            Color.blue(palette.accentColor)
        )

        // 1. Fundo de alto contraste + imagem temática opcional nos trechos de atenção (se existir no drawable)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        if (isAttentionSegment) {
            val topicBitmap = resolveTopicBitmap(scene)
            if (topicBitmap != null) {
                drawTopicBackground(canvas, topicBitmap, width, height, localTime)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayScrimPaint)
            }
        }

        val safeMarginX = width * 0.025f
        val safeMarginY = height * 0.025f
        val safeWidth = width * 0.95f

        // 2. Título no topo (~30%+ maior, até 2 linhas sem truncar, sublinhado de destaque)
        val titleBottomY = drawTopTitle(canvas, videoTitle, width, height, safeMarginY, safeWidth)

        // 3. Layout específico para Horizontal (16:9) vs Vertical (9:16)
        if (aspect == VideoAspect.HORIZONTAL_16_9) {
            val textAreaLeft = safeMarginX
            val textAreaWidth = (width - safeMarginX * 2f) * 0.67f
            val avatarZoneLeft = textAreaLeft + textAreaWidth + (width * 0.02f)
            val avatarZoneRight = width - safeMarginX

            drawTextBackdrop(
                canvas = canvas,
                left = textAreaLeft - 14f,
                top = titleBottomY + 10f,
                right = textAreaLeft + textAreaWidth + 14f,
                bottom = height - safeMarginY
            )

            val headlineY = drawHeadline(
                canvas = canvas,
                text = scene.onScreenText,
                textRate = scene.textRate,
                isAttentionSegment = isAttentionSegment,
                areaLeft = textAreaLeft,
                areaWidth = textAreaWidth,
                topY = titleBottomY + 38f,
                centerHorizontal = false
            )

            drawProgressiveCaption(
                canvas = canvas,
                visibleWords = visibleWords,
                normalizedKeywords = normalizedKeywords,
                isAttentionSegment = isAttentionSegment,
                areaLeft = textAreaLeft,
                areaWidth = textAreaWidth,
                topY = headlineY + 38f,
                maxVisibleLines = 6,
                fontSize = 52f
            )

            drawAvatar(
                canvas = canvas,
                mouthState = mouthState,
                localTime = localTime,
                isAttentionSegment = isAttentionSegment,
                zoneLeft = avatarZoneLeft,
                zoneTop = titleBottomY + 24f,
                zoneRight = avatarZoneRight,
                zoneBottom = height - safeMarginY,
                scaleFactor = 0.65f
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
                topY = titleBottomY + 30f,
                centerHorizontal = true
            )

            val avatarZoneTop = headlineY + 18f
            val avatarZoneBottom = height * 0.54f

            drawAvatar(
                canvas = canvas,
                mouthState = mouthState,
                localTime = localTime,
                isAttentionSegment = isAttentionSegment,
                zoneLeft = safeMarginX,
                zoneTop = avatarZoneTop,
                zoneRight = width - safeMarginX,
                zoneBottom = avatarZoneBottom,
                scaleFactor = 0.63f
            )

            val captionTop = avatarZoneBottom + 24f
            drawTextBackdrop(
                canvas = canvas,
                left = textAreaLeft - 12f,
                top = captionTop - 8f,
                right = textAreaLeft + textAreaWidth + 12f,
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
                fontSize = 50f
            )
        }

        FileOutputStream(outputFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
        }
        bitmap.recycle()
    }

    private fun drawTopTitle(
        canvas: Canvas,
        title: String,
        screenWidth: Int,
        screenHeight: Int,
        safeMarginY: Float,
        safeWidth: Float
    ): Float {
        // ~30%+ maior que o original (46f -> 62f no horizontal; 42f -> 56f no vertical)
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
        fontSize: Float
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
                    canvas.drawRoundRect(
                        RectF(
                            wordX - 7f,
                            currentY - effectiveSize * 0.88f,
                            wordX + wordWidth + 7f,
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

    private fun drawAvatar(
        canvas: Canvas,
        mouthState: MouthState,
        localTime: Double,
        isAttentionSegment: Boolean,
        zoneLeft: Float,
        zoneTop: Float,
        zoneRight: Float,
        zoneBottom: Float,
        scaleFactor: Float
    ) {
        val sourceBitmap = when (mouthState) {
            MouthState.CLOSED -> bitmapClosed
            MouthState.OPEN -> bitmapOpen
            MouthState.O_SHAPE -> bitmapO
        } ?: return

        val zoneWidth = (zoneRight - zoneLeft).coerceAtLeast(100f)
        val zoneHeight = (zoneBottom - zoneTop).coerceAtLeast(100f)

        val breathAmp = if (isAttentionSegment) 0.02f else 0.01f
        val subtleBreath = 1f + (breathAmp * sin(localTime * 2.5).toFloat())
        val aspect = sourceBitmap.width.toFloat() / sourceBitmap.height.toFloat()
        var targetHeight = zoneHeight * scaleFactor * subtleBreath
        var targetWidth = targetHeight * aspect

        if (targetWidth > zoneWidth * 0.94f) {
            targetWidth = zoneWidth * 0.94f
            targetHeight = targetWidth / aspect
        }

        val left = zoneLeft + (zoneWidth - targetWidth) / 2f
        val top = zoneTop + (zoneHeight - targetHeight) / 2f
        val destRect = RectF(left, top, left + targetWidth, top + targetHeight)

        canvas.drawRoundRect(destRect, 24f, 24f, avatarFramePaint)
        canvas.drawBitmap(sourceBitmap, null, destRect, smoothBitmapPaint)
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

    private fun resolvePaletteForSegment(
        scene: NormalizedScene,
        progress: Double,
        isAttentionSegment: Boolean
    ): ColorPalette {
        val baseIndex = abs((scene.onScreenText + scene.narration).hashCode()) % colorPalettes.size
        val phaseStep = when {
            isAttentionSegment && progress > 0.5 -> 2
            isAttentionSegment -> 1
            progress > 0.65 -> 1
            else -> 0
        }
        return colorPalettes[(baseIndex + phaseStep) % colorPalettes.size]
    }

    private fun resolveTopicBitmap(scene: NormalizedScene): Bitmap? {
        val combined = (scene.keywords.joinToString(" ") + " " + scene.onScreenText + " " + scene.narration).lowercase()
        val drawableName = when {
            listOf("carro", "corrida", "velocidade", "motor", "pista", "piloto").any { combined.contains(it) } -> "topic_carro"
            listOf("dinheiro", "mercado", "bolsa", "juros", "economia", "preço", "preco").any { combined.contains(it) } -> "topic_economia"
            listOf("tecnologia", "ia", "inteligência", "inteligencia", "sistema", "digital", "dados").any { combined.contains(it) } -> "topic_tecnologia"
            else -> null
        } ?: return null

        val resId = context.resources.getIdentifier(drawableName, "drawable", context.packageName)
        return if (resId != 0) loadDrawableBitmap(resId) else null
    }

    private fun loadDrawableBitmap(resId: Int): Bitmap? {
        return runCatching { BitmapFactory.decodeResource(context.resources, resId) }.getOrNull()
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
