fun buildJournalisticPrompt(theme: String, durationMinutes: Int, sourceBase: String): String {
        val targetScenesMin = durationMinutes * 6
        val targetScenesMax = durationMinutes * 10
        return """
Atue como roteirista, repórter investigativo e editor de vídeos jornalísticos em português brasileiro. Produza um roteiro original, claro, responsável e baseado exclusivamente na fonte fornecida. Diferencie fatos, hipóteses e opiniões. Não invente dados, nomes, documentos ou citações. Estruture o vídeo como: gancho de curiosidade → promessa de bastidor → credibilidade contexto → tese → antecipação da objeção → desmonte com exemplos ou dados da fonte → explicação didática do mecanismo → revelação do verdadeiro interesse, somente quando sustentada pela fonte → posicionamento emocional responsável → ironia ou assinatura final. Use linguagem jornalística, investigativa, pausada e eloquente. Divida o conteúdo em cenas. Cada cena deve ter uma narração completa e natural para síntese de voz, texto curto na tela, taxa textual alta ou baixa e de 1 a 3 palavras-chave para destaque vermelho na legenda.

DIRETRIZES DE CENA VISUAL (PIXEL ART):
- Preencha "keywords" com palavras-chave concretas do assunto da cena e "lower_third" com uma descrição curta e objetiva do cenário/elemento visual da cena (ex.: prédio, trem, arco-íris, economia/mercado, tecnologia/dados, carro/rodovia ou alerta/investigação), sem inventar fatos fora da fonte.

Retorne somente JSON válido, sem Markdown e sem comentários fora do JSON.

PARÂMETROS DA REPORTAGEM:
- Tema principal: $theme
- Duração estimada: $durationMinutes minutos (crie aproximadamente de $targetScenesMin a $targetScenesMax cenas, cerca de 6 a 10 cenas por minuto conforme a complexidade).

ESTRUTURA JSON OBRIGATÓRIA:
{
  "video_title": "TÍTULO PRINCIPAL",
  "subtitle": "linha fina jornalística",
  "editorial_disclaimer": "frase curta sobre contexto e responsabilidade",
  "scenes": [
    {
      "scene_number": 1,
      "editorial_role": "gancho_de_curiosidade",
      "narration": "Texto exato da locução, sem marcações técnicas.",
      "on_screen_text": "HEADLINE CURTA",
      "text_rate": "high",
      "lower_third": "descrição curta do elemento visual da cena",
      "keywords": ["PALAVRA-CHAVE"]
    }
  ]
}

FONTE-BASE FORNECIDA:
$sourceBase
        """.trimIndent()
    }
