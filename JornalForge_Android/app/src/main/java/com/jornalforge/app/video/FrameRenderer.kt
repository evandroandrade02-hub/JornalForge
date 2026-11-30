package com.jornalforge.app.video

import android.content.Context
import android.graphics.*
import com.jornalforge.app.audio.MouthState
import com.jornalforge.app.model.NormalizedScene
import com.jornalforge.app.model.VideoAspect
import java.io.File
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class FrameRenderer(private val context: Context) {

    // Sequência editorial fixa e previsível de alto contraste por cena
    private val colorPalettes = listOf(
        ColorPalette(
            bgColor = Color.parseColor("#0D1B2A"),      // Azul-marinho jornalístico
            accentColor = Color.parseColor("#FF3B30"),  // Vermelho vivo de destaque
            backdropColor = Color.parseColor("#CC070D16")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#101D2C"),      // Azul-ardósia profundo
            accentColor = Color.parseColor("#00E5FF"),  // Ciano de contraste
            backdropColor = Color.parseColor("#CC081018")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#0B231D"),      // Verde-escuro editorial
            accentColor = Color.parseColor("#FFD60A"),  // Amarelo ouro de destaque
            backdropColor = Color.parseColor("#CC061410")
        ),
        ColorPalette(
            bgColor = Color.parseColor("#240F14"),      // Vinho/bordô escuro
            accentColor = Color.parseColor("#FF9F0A"),  // Laranja forte de destaque
            backdropColor = Color.parseColor("#CC14080B")
        )
    )

    private enum class PixelSubject {
        BUILDING,
        RAINBOW,
        TRAIN,
        ECONOMY,
        TECH,
        ROAD_VEHICLE,
        ALERT_INVESTIGATION,
        GENERIC_SCENE
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val pixelPaint = Paint().apply {
        isAntiAlias = false
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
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
            val stepPhase = frameStep % 3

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

            val palette = resolveConsistentPalette(scene, isAttentionSegment)
            bgPaint.color = palette.bgColor
            underlinePaint.color = palette.accentColor
            textBackdropPaint.color = palette.backdropColor
            captionKeywordPaint.color = palette.accentColor
            borderPaint.color = palette.accentColor
            keywordHighlightPaint.color = Color.argb(
                if (stepPhase == 2) 95 else 70,
                Color.red(palette.accentColor),
                Color.green(palette.accentColor),
                Color.blue(palette.accentColor)
            )

            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            val safeMarginX = width * 0.025f
            val safeMarginY = height * 0.025f
            val safeWidth = width * 0.95f

            val titleBottomY = drawTopTitle(canvas, videoTitle, width, height, safeMarginY, safeWidth)
            val subject = resolvePixelSubject(scene)

            if (!sceneImagePath.isNullOrBlank()) {
                sceneBitmap = runCatching { BitmapFactory.decodeFile(sceneImagePath) }.getOrNull()
            }

            if (aspect == VideoAspect.HORIZONTAL_16_9) {
                val contentTop = titleBottomY + 14f
                val contentBottom = height - safeMarginY
                val gap = 24f

                val textLeft = safeMarginX
                val textWidth = safeWidth * 0.56f
                val artLeft = textLeft + textWidth + gap
                val artWidth = (safeMarginX + safeWidth) - artLeft

                drawTextBackdrop(
                    canvas = canvas,
                    left = textLeft,
                    top = contentTop,
                    right = textLeft + textWidth,
                    bottom = contentBottom
                )

                val headlineY = drawHeadline(
                    canvas = canvas,
                    text = scene.onScreenText,
                    textRate = scene.textRate,
                    isAttentionSegment = isAttentionSegment,
                    areaLeft = textLeft + 22f,
                    areaWidth = textWidth - 44f,
                    topY = contentTop + 18f,
                    centerHorizontal = false
                )

                drawProgressiveCaption(
                    canvas = canvas,
                    visibleWords = visibleWords,
                    normalizedKeywords = normalizedKeywords,
                    isAttentionSegment = isAttentionSegment,
                    areaLeft = textLeft + 22f,
                    areaWidth = textWidth - 44f,
                    topY = headlineY + 28f,
                    maxVisibleLines = 6,
                    fontSize = 50f,
                    stepPhase = stepPhase,
                    centerLines = false
                )

                drawSplitPixelArtPanel(
                    canvas = canvas,
                    rect = RectF(artLeft, contentTop, artLeft + artWidth, contentBottom),
                    subject = subject,
                    palette = palette,
                    stepPhase = stepPhase,
                    localTime = localTime,
                    customBitmap = sceneBitmap
                )
            } else {
                val contentTop = titleBottomY + 12f
                val contentBottom = height - safeMarginY
                val artHeight = (contentBottom - contentTop) * 0.36f
                val artRect = RectF(
                    safeMarginX,
                    contentTop,
                    safeMarginX + safeWidth,
                    contentTop + artHeight
                )

                drawSplitPixelArtPanel(
                    canvas = canvas,
                    rect = artRect,
                    subject = subject,
                    palette = palette,
                    stepPhase = stepPhase,
                    localTime = localTime,
                    customBitmap = sceneBitmap
                )

                val textTop = artRect.bottom + 16f
                drawTextBackdrop(
                    canvas = canvas,
                    left = safeMarginX,
                    top = textTop,
                    right = safeMarginX + safeWidth,
                    bottom = contentBottom
                )

                val headlineY = drawHeadline(
                    canvas = canvas,
                    text = scene.onScreenText,
                    textRate = scene.textRate,
                    isAttentionSegment = isAttentionSegment,
                    areaLeft = safeMarginX + 18f,
                    areaWidth = safeWidth - 36f,
                    topY = textTop + 14f,
                    centerHorizontal = true
                )

                drawProgressiveCaption(
                    canvas = canvas,
                    visibleWords = visibleWords,
                    normalizedKeywords = normalizedKeywords,
                    isAttentionSegment = isAttentionSegment,
                    areaLeft = safeMarginX + 18f,
                    areaWidth = safeWidth - 36f,
                    topY = headlineY + 22f,
                    maxVisibleLines = 6,
                    fontSize = 48f,
                    stepPhase = stepPhase,
                    centerLines = true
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

    private fun resolvePixelSubject(scene: NormalizedScene): PixelSubject {
        // Prioriza palavras-chave, manchete e contexto da cena antes da narração completa
        val highPriorityText = (
            scene.keywords.joinToString(" ") + " " +
                scene.onScreenText + " " +
                scene.lowerThird
            ).lowercase()
        val fullSceneText = "$highPriorityText ${scene.narration.lowercase()}"

        fun matchesAny(source: String, terms: List<String>): Boolean {
            return terms.any { term -> source.contains(term) }
        }

        val orderedChecks: List<Pair<PixelSubject, List<String>>> = listOf(
            PixelSubject.RAINBOW to listOf(
                "arco iris", "arco-íris", "arco-iris", "arco íris", "rainbow", "ceu", "céu", "chuva", "nuvem", "nuvens"
            ),
            PixelSubject.TRAIN to listOf(
                "trem", "trens", "metro", "metrô", "ferrovia", "trilho", "trilhos", "locomotiva", "vagao", "vagão", "estacao", "estação"
            ),
            PixelSubject.BUILDING to listOf(
                "predio", "prédio", "predios", "prédios", "edificio", "edifício", "torre", "apartamento", "construcao", "construção", "obra"
            ),
            PixelSubject.ECONOMY to listOf(
                "dinheiro", "mercado", "bolsa", "juros", "economia", "preço", "preco", "finanças", "financas", "lucro", "imposto", "inflação", "inflacao", "banco", "moeda", "dólar", "dolar", "real"
            ),
            PixelSubject.TECH to listOf(
                "tecnologia", "ia", "inteligência", "inteligencia", "sistema", "digital", "dados", "servidor", "rede", "algoritmo", "software", "código", "codigo", "internet", "robô", "robo"
            ),
            PixelSubject.ROAD_VEHICLE to listOf(
                "carro", "carros", "rodovia", "estrada", "trânsito", "transito", "motor", "veículo", "veiculo", "caminhão", "caminhao", "moto", "pista", "velocidade", "pedágio", "pedagio"
            ),
            PixelSubject.ALERT_INVESTIGATION to listOf(
                "investigação", "investigacao", "alerta", "denúncia", "denuncia", "risco", "fraude", "escândalo", "escandalo", "segredo", "bastidor", "urgente", "falha", "problema"
            )
        )

        for ((subject, terms) in orderedChecks) {
            if (matchesAny(highPriorityText, terms)) return subject
        }
        for ((subject, terms) in orderedChecks) {
            if (matchesAny(fullSceneText, terms)) return subject
        }
        return PixelSubject.GENERIC_SCENE
    }

    private fun drawSplitPixelArtPanel(
        canvas: Canvas,
        rect: RectF,
        subject: PixelSubject,
        palette: ColorPalette,
        stepPhase: Int,
        localTime: Double,
        customBitmap: Bitmap?
    ) {
        if (rect.width() <= 20f || rect.height() <= 20f) return

        canvas.save()
        canvas.clipRect(rect)

        if (customBitmap != null) {
            val scale = maxOf(rect.width() / customBitmap.width, rect.height() / customBitmap.height) *
                (1.02f + 0.015f * sin(localTime * 0.8).toFloat())
            val drawW = customBitmap.width * scale
            val drawH = customBitmap.height * scale
            val left = rect.centerX() - drawW / 2f
            val top = rect.centerY() - drawH / 2f
            canvas.drawBitmap(customBitmap, null, RectF(left, top, left + drawW, top + drawH), smoothBitmapPaint)
        } else {
            when (subject) {
                PixelSubject.BUILDING -> drawPixelBuildingScene(canvas, rect, stepPhase, palette.accentColor)
                PixelSubject.RAINBOW -> drawPixelRainbowScene(canvas, rect, stepPhase)
                PixelSubject.TRAIN -> drawPixelTrainScene(canvas, rect, stepPhase, palette.accentColor)
                PixelSubject.ECONOMY -> drawPixelEconomyScene(canvas, rect, stepPhase, palette.accentColor)
                PixelSubject.TECH -> drawPixelTechScene(canvas, rect, stepPhase, palette.accentColor)
                PixelSubject.ROAD_VEHICLE -> drawPixelRoadScene(canvas, rect, stepPhase, palette.accentColor)
                PixelSubject.ALERT_INVESTIGATION -> drawPixelAlertScene(canvas, rect, stepPhase, palette.accentColor)
                PixelSubject.GENERIC_SCENE -> drawPixelCityScene(canvas, rect, stepPhase, palette.accentColor)
            }
        }

        canvas.drawRect(rect, borderPaint)
        canvas.restore()
    }

    private fun drawPixelBuildingScene(canvas: Canvas, rect: RectF, stepPhase: Int, accentColor: Int) {
        val px = 16f
        pixelPaint.color = Color.parseColor("#0B1320")
        canvas.drawRect(rect, pixelPaint)

        pixelPaint.color = Color.parseColor("#F8FAFC")
        val starBlink = if (stepPhase == 1) 0f else px
        canvas.drawRect(rect.left + px * 3f + starBlink, rect.top + px * 2f, rect.left + px * 4f + starBlink, rect.top + px * 3f, pixelPaint)
        canvas.drawRect(rect.right - px * 5f, rect.top + px * 3f - starBlink * 0.5f, rect.right - px * 4f, rect.top + px * 4f - starBlink * 0.5f, pixelPaint)

        val bLeft = rect.centerX() - px * 6f
        val bRight = rect.centerX() + px * 6f
        val bTop = rect.top + px * 4f
        val bBottom = rect.bottom - px * 2f

        pixelPaint.color = Color.parseColor("#1E293B")
        canvas.drawRect(bLeft, bTop, bRight, bBottom, pixelPaint)

        pixelPaint.color = accentColor
        canvas.drawRect(bLeft, bTop, bLeft + px, bBottom, pixelPaint)

        var y = bTop + px * 2f
        var row = 0
        while (y + px * 2f < bBottom - px) {
            var x = bLeft + px * 2.5f
            var col = 0
            while (x + px * 1.5f < bRight - px) {
                val lit = ((row + col + stepPhase) % 3) != 0
                pixelPaint.color = if (lit) Color.parseColor("#FDE047") else Color.parseColor("#0F172A")
                canvas.drawRect(x, y, x + px * 1.4f, y + px * 1.4f, pixelPaint)
                x += px * 2.4f
                col++
            }
            y += px * 2.6f
            row++
        }

        pixelPaint.color = Color.parseColor("#334155")
        canvas.drawRect(rect.left, bBottom, rect.right, rect.bottom, pixelPaint)
    }

    private fun drawPixelRainbowScene(canvas: Canvas, rect: RectF, stepPhase: Int) {
        val px = 16f
        pixelPaint.color = Color.parseColor("#102A43")
        canvas.drawRect(rect, pixelPaint)

        pixelPaint.color = Color.parseColor("#FBBF24")
        canvas.drawRect(rect.right - px * 6f, rect.top + px * 2f, rect.right - px * 2f, rect.top + px * 6f, pixelPaint)

        val rainbowColors = listOf(
            Color.parseColor("#EF4444"),
            Color.parseColor("#F97316"),
            Color.parseColor("#FACC15"),
            Color.parseColor("#22C55E"),
            Color.parseColor("#38BDF8")
        )

        val archCenterX = rect.centerX()
        val archBaseY = rect.bottom - px * 4f
        val maxRadius = min(rect.width() * 0.42f, rect.height() * 0.65f)

        rainbowColors.forEachIndexed { idx, color ->
            val radius = maxRadius - (idx * px * 1.15f)
            if (radius > px * 2f) {
                pixelPaint.color = color
                val steps = 22
                for (i in 0..steps) {
                    val t = i.toFloat() / steps.toFloat()
                    val angle = Math.PI * t
                    val rawX = archCenterX - (cos(angle).toFloat() * radius)
                    val rawY = archBaseY - (sin(angle).toFloat() * radius) + (if (stepPhase == 1 && i % 2 == 0) -px * 0.4f else 0f)
                    val snapX = (rawX / px).toInt() * px
                    val snapY = (rawY / px).toInt() * px
                    canvas.drawRect(snapX, snapY, snapX + px, snapY + px, pixelPaint)
                }
            }
        }

        val cloudShift = (stepPhase - 1) * px * 0.5f
        pixelPaint.color = Color.parseColor("#E2E8F0")
        canvas.drawRect(rect.left + px * 2f + cloudShift, archBaseY - px * 2f, rect.left + px * 8f + cloudShift, archBaseY + px, pixelPaint)
        canvas.drawRect(rect.right - px * 8f - cloudShift, archBaseY - px * 2f, rect.right - px * 2f - cloudShift, archBaseY + px, pixelPaint)

        pixelPaint.color = Color.parseColor("#14532D")
        canvas.drawRect(rect.left, rect.bottom - px * 2.5f, rect.right, rect.bottom, pixelPaint)
    }

    private fun drawPixelTrainScene(canvas: Canvas, rect: RectF, stepPhase: Int, accentColor: Int) {
        val px = 16f
        pixelPaint.color = Color.parseColor("#0F172A")
        canvas.drawRect(rect, pixelPaint)

        val trackY = rect.bottom - px * 3.5f
        val trainMoveX = (stepPhase - 1) * px * 1.8f

        pixelPaint.color = Color.parseColor("#CBD5E1")
        val smokeBaseX = rect.centerX() + px * 3.5f + trainMoveX
        canvas.drawRect(smokeBaseX, trackY - px * 6.5f - stepPhase * px * 0.6f, smokeBaseX + px * 1.5f, trackY - px * 5f - stepPhase * px * 0.6f, pixelPaint)
        canvas.drawRect(smokeBaseX + px * 1.5f, trackY - px * 8.5f - stepPhase * px * 0.8f, smokeBaseX + px * 3f, trackY - px * 7f - stepPhase * px * 0.8f, pixelPaint)

        val bodyLeft = rect.centerX() - px * 6.5f + trainMoveX
        val bodyRight = rect.centerX() + px * 5.5f + trainMoveX
        val bodyTop = trackY - px * 4.2f
        val bodyBottom = trackY - px * 1.0f

        pixelPaint.color = accentColor
        canvas.drawRect(bodyLeft, bodyTop, bodyRight, bodyBottom, pixelPaint)

        pixelPaint.color = Color.parseColor("#1E293B")
        canvas.drawRect(bodyLeft + px * 0.8f, bodyTop - px * 1.2f, bodyLeft + px * 3.2f, bodyTop, pixelPaint)

        pixelPaint.color = Color.parseColor("#FEF08A")
        for (w in 0..3) {
            val wx = bodyLeft + px * 4.2f + (w * px * 2.2f)
            canvas.drawRect(wx, bodyTop + px * 0.8f, wx + px * 1.3f, bodyTop + px * 1.9f, pixelPaint)
        }

        pixelPaint.color = Color.parseColor("#FFFBEB")
        canvas.drawRect(bodyRight, bodyTop + px * 1.5f, bodyRight + px * 0.8f, bodyTop + px * 2.5f, pixelPaint)

        pixelPaint.color = Color.parseColor("#94A3B8")
        listOf(bodyLeft + px * 2f, bodyLeft + px * 6.5f, bodyLeft + px * 10.5f).forEach { wheelX ->
            canvas.drawRect(wheelX, trackY - px * 1.1f, wheelX + px * 1.4f, trackY + px * 0.2f, pixelPaint)
        }

        pixelPaint.color = Color.parseColor("#64748B")
        canvas.drawRect(rect.left, trackY + px * 0.3f, rect.right, trackY + px * 0.9f, pixelPaint)
        pixelPaint.color = Color.parseColor("#334155")
        canvas.drawRect(rect.left, trackY + px * 1.3f, rect.right, trackY + px * 1.8f, pixelPaint)
    }

    private fun drawPixelEconomyScene(canvas: Canvas, rect: RectF, stepPhase: Int, accentColor: Int) {
        val px = 16f
        pixelPaint.color = Color.parseColor("#0A192F")
        canvas.drawRect(rect, pixelPaint)

        val baseY = rect.bottom - px * 3f
        val barHeights = listOf(3f, 5f, 4f, 7f, 6f + stepPhase * 0.6f)
        val totalBars = barHeights.size
        val barW = ((rect.width() - px * 6f) / (totalBars * 1.6f)).coerceAtLeast(px * 1.6f)
        val startX = rect.left + px * 3f

        barHeights.forEachIndexed { idx, h ->
            val left = startX + idx * (barW * 1.6f)
            val top = (baseY - h * px).coerceAtLeast(rect.top + px * 3f)
            pixelPaint.color = if (idx == totalBars - 1) accentColor else Color.parseColor("#22C55E")
            canvas.drawRect(left, top, left + barW, baseY, pixelPaint)
        }

        // Linha ascendente em pixels acima das barras
        pixelPaint.color = Color.parseColor("#FACC15")
        for (i in 0 until totalBars) {
            val x = startX + i * (barW * 1.6f) + barW * 0.25f
            val y = (baseY - (barHeights[i] + 1.8f) * px).coerceAtLeast(rect.top + px * 2f)
            canvas.drawRect(x, y, x + px * 1.2f, y + px * 1.2f, pixelPaint)
        }

        pixelPaint.color = Color.parseColor("#334155")
        canvas.drawRect(rect.left, baseY, rect.right, rect.bottom, pixelPaint)
    }

    private fun drawPixelTechScene(canvas: Canvas, rect: RectF, stepPhase: Int, accentColor: Int) {
        val px = 16f
        pixelPaint.color = Color.parseColor("#081221")
        canvas.drawRect(rect, pixelPaint)

        val cx = rect.centerX()
        val cy = rect.centerY()

        // Núcleo central em blocos de pixel
        pixelPaint.color = Color.parseColor("#1E293B")
        canvas.drawRect(cx - px * 4f, cy - px * 3f, cx + px * 4f, cy + px * 3f, pixelPaint)

        pixelPaint.color = accentColor
        val corePad = if (stepPhase == 1) px * 1.5f else px * 2f
        canvas.drawRect(cx - corePad, cy - corePad, cx + corePad, cy + corePad, pixelPaint)

        // Trilhas/nós conectados ao núcleo
        pixelPaint.color = Color.parseColor("#38BDF8")
        val nodeShift = (stepPhase - 1) * px * 0.6f
        canvas.drawRect(rect.left + px * 2f, cy - px * 0.5f + nodeShift, cx - px * 4f, cy + px * 0.5f + nodeShift, pixelPaint)
        canvas.drawRect(cx + px * 4f, cy - px * 0.5f - nodeShift, rect.right - px * 2f, cy + px * 0.5f - nodeShift, pixelPaint)
        canvas.drawRect(cx - px * 0.5f, rect.top + px * 2f, cx + px * 0.5f, cy - px * 3f, pixelPaint)
        canvas.drawRect(cx - px * 0.5f, cy + px * 3f, cx + px * 0.5f, rect.bottom - px * 2f, pixelPaint)
    }

    private fun drawPixelRoadScene(canvas: Canvas, rect: RectF, stepPhase: Int, accentColor: Int) {
        val px = 16f
        pixelPaint.color = Color.parseColor("#0F172A")
        canvas.drawRect(rect, pixelPaint)

        val roadTop = rect.top + (rect.height() * 0.45f)
        pixelPaint.color = Color.parseColor("#1E293B")
        canvas.drawRect(rect.left, roadTop, rect.right, rect.bottom, pixelPaint)

        // Faixa tracejada da pista movendo-se em passos
        pixelPaint.color = Color.parseColor("#FACC15")
        val dashShift = (stepPhase - 1) * px * 2f
        var dx = rect.left + px + dashShift
        val dashY = roadTop + (rect.height() - roadTop) * 0.48f
        while (dx < rect.right - px * 2f) {
            canvas.drawRect(dx, dashY, dx + px * 2.5f, dashY + px * 0.7f, pixelPaint)
            dx += px * 4.5f
        }

        // Veículo estilizado em pixel art na pista
        val carMove = (stepPhase - 1) * px * 1.5f
        val carW = px * 7f
        val carH = px * 3f
        val carLeft = rect.centerX() - carW / 2f + carMove
        val carTop = roadTop - px * 1.2f

        pixelPaint.color = accentColor
        canvas.drawRect(carLeft, carTop, carLeft + carW, carTop + carH, pixelPaint)
        pixelPaint.color = Color.parseColor("#38BDF8")
        canvas.drawRect(carLeft + px * 1.5f, carTop - px * 1.3f, carLeft + carW - px * 1.5f, carTop, pixelPaint)
        pixelPaint.color = Color.parseColor("#FFFBEB")
        canvas.drawRect(carLeft + carW, carTop + px * 1.2f, carLeft + carW + px * 0.8f, carTop + px * 2.2f, pixelPaint)
    }

    private fun drawPixelAlertScene(canvas: Canvas, rect: RectF, stepPhase: Int, accentColor: Int) {
        val px = 16f
        pixelPaint.color = Color.parseColor("#1C0B0E")
        canvas.drawRect(rect, pixelPaint)

        val cx = rect.centerX()
        val cy = rect.centerY()

        // Moldura de alerta em blocos
        pixelPaint.color = if (stepPhase == 2) accentColor else Color.parseColor("#EF4444")
        canvas.drawRect(cx - px * 4.5f, cy - px * 4.5f, cx + px * 4.5f, cy + px * 4.5f, pixelPaint)

        pixelPaint.color = Color.parseColor("#0F172A")
        canvas.drawRect(cx - px * 3.5f, cy - px * 3.5f, cx + px * 3.5f, cy + px * 3.5f, pixelPaint)

        // Barra e ponto de exclamação em pixel
        pixelPaint.color = Color.parseColor("#FACC15")
        canvas.drawRect(cx - px * 0.7f, cy - px * 2.4f, cx + px * 0.7f, cy + px * 0.7f, pixelPaint)
        canvas.drawRect(cx - px * 0.7f, cy + px * 1.4f, cx + px * 0.7f, cy + px * 2.5f, pixelPaint)
    }

    private fun drawPixelCityScene(canvas: Canvas, rect: RectF, stepPhase: Int, accentColor: Int) {
        val px = 16f
        pixelPaint.color = Color.parseColor("#090D16")
        canvas.drawRect(rect, pixelPaint)

        val baseY = rect.bottom - px * 2.5f
        val heights = listOf(5f, 8f, 6f, 9f, 7f)
        val colWidth = (rect.width() / heights.size).coerceAtLeast(px * 3f)

        heights.forEachIndexed { idx, hUnits ->
            val left = rect.left + idx * colWidth + px * 0.5f
            val right = (left + colWidth - px).coerceAtMost(rect.right - px * 0.5f)
            val top = (baseY - hUnits * px).coerceAtLeast(rect.top + px * 2f)

            pixelPaint.color = if (idx % 2 == 0) Color.parseColor("#1E293B") else Color.parseColor("#162032")
            canvas.drawRect(left, top, right, baseY, pixelPaint)

            if ((idx + stepPhase) % 3 == 0) {
                pixelPaint.color = accentColor
                canvas.drawRect(left, top, right, top + px * 0.5f, pixelPaint)
            }
        }

        pixelPaint.color = Color.parseColor("#334155")
        canvas.drawRect(rect.left, baseY, rect.right, rect.bottom, pixelPaint)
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
        var fontSize = if (screenWidth > screenHeight) 56f else 50f
        titlePaint.textSize = fontSize
        var lines = wrapWordsIntoLines(title.uppercase(), titlePaint, safeWidth)

        while (lines.size > 2 && fontSize > 30f) {
            fontSize -= 2f
            titlePaint.textSize = fontSize
            lines = wrapWordsIntoLines(title.uppercase(), titlePaint, safeWidth)
        }

        val centerX = screenWidth / 2f
        var currentY = safeMarginY + fontSize + 10f
        var maxLineW = 0f

        for (line in lines) {
            canvas.drawText(line, centerX, currentY, titlePaint)
            val w = titlePaint.measureText(line)
            if (w > maxLineW) maxLineW = w
            currentY += fontSize * 1.2f
        }

        val underlineTop = currentY - (fontSize * 0.72f)
        val halfW = (maxLineW / 2f).coerceAtLeast(200f)
        canvas.drawRect(centerX - halfW, underlineTop, centerX + halfW, underlineTop + 7f, underlinePaint)

        return underlineTop + 18f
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
        val boost = if (isAttentionSegment) 4f else 0f
        val baseSize = (if (textRate.equals("high", ignoreCase = true)) 52f else 44f) + boost
        headlinePaint.textSize = baseSize
        headlinePaint.textAlign = if (centerHorizontal) Paint.Align.CENTER else Paint.Align.LEFT

        val lines = wrapWordsIntoLines(text.uppercase(), headlinePaint, areaWidth)
        var currentY = topY + baseSize
        val drawX = if (centerHorizontal) areaLeft + (areaWidth / 2f) else areaLeft

        for (line in lines) {
            canvas.drawText(line, drawX, currentY, headlinePaint)
            currentY += baseSize * 1.2f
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
        stepPhase: Int,
        centerLines: Boolean
    ) {
        if (visibleWords.isEmpty()) return

        val effectiveSize = if (isAttentionSegment) fontSize + 2f else fontSize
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
            var wordX = if (centerLines) {
                areaLeft + ((areaWidth - totalLineWidth) / 2f).coerceAtLeast(0f)
            } else {
                areaLeft
            }

            for (word in lineWords) {
                val cleanedWord = cleanPunctuation(word).lowercase()
                val isKeyword = normalizedKeywords.any { kw ->
                    cleanedWord == kw || (kw.length > 3 && cleanedWord.contains(kw))
                }
                val wordWidth = captionNormalPaint.measureText(word)

                if (isKeyword) {
                    val pulsePad = if (stepPhase == 2) 8f else 6f
                    canvas.drawRoundRect(
                        RectF(
                            wordX - pulsePad,
                            currentY - effectiveSize * 0.88f,
                            wordX + wordWidth + pulsePad,
                            currentY + 10f
                        ),
                        10f,
                        10f,
                        keywordHighlightPaint
                    )
                }

                val paintToUse = if (isKeyword) captionKeywordPaint else captionNormalPaint
                canvas.drawText(word, wordX, currentY, paintToUse)
                wordX += wordWidth + spaceWidth
            }
            currentY += effectiveSize * 1.28f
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
        canvas.drawRoundRect(RectF(left, top, right, bottom), 18f, 18f, textBackdropPaint)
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
