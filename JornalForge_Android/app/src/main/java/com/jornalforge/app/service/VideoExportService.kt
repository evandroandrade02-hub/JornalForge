private suspend fun fetchSceneImageAutomatically(
        videoTitle: String,
        scene: NormalizedScene,
        aspect: VideoAspect,
        targetFile: File
    ): File? = withContext(Dispatchers.IO) {
        val primaryQuery = scene.visualQuery.ifBlank {
            ScriptParser.buildSceneVisualQuery(
                videoTitle = videoTitle,
                onScreenText = scene.onScreenText,
                narration = scene.narration,
                keywords = scene.keywords
            )
        }
        val fallbackQuery = buildString {
            val kw = scene.keywords.take(2).joinToString(" ")
            append(if (kw.isNotBlank()) kw else scene.onScreenText.take(30))
            append(" cinematic pixel art no text")
        }.trim()

        val width = aspect.width.coerceAtMost(1024)
        val height = aspect.height.coerceAtMost(1024)

        for (query in listOf(primaryQuery, fallbackQuery).distinct()) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val endpoint = "https://image.pollinations.ai/prompt/$encoded?width=$width&height=$height&nologo=true"
            var connection: HttpURLConnection? = null
            try {
                val url = URL(endpoint)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "Mozilla/5.0 JornalForge-Android/1.0")
                }
                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    connection.inputStream.use { input ->
                        FileOutputStream(targetFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (targetFile.exists() && targetFile.length() > 1500L) {
                        return@withContext targetFile
                    }
                }
                targetFile.delete()
            } catch (_: Exception) {
                targetFile.delete()
            } finally {
                connection?.disconnect()
            }
        }
        null
    }
