package com.chamjolim.bcrenhancer.ai

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

const val DEFAULT_GEMINI_MODEL = "gemini-flash-lite-latest"

data class TranscriptSegment(
    val speaker: String,
    val startSec: Int,
    val text: String
)

data class CallTranscript(
    val summary: String,
    val keywords: List<String>,
    val segments: List<TranscriptSegment>,
    val modelUsed: String = DEFAULT_GEMINI_MODEL,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class AiChatMessage(
    val role: String, // "user" or "model"
    val text: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

data class StoredCallAnalysis(
    val transcript: CallTranscript,
    val chatHistory: List<AiChatMessage> = emptyList()
)

object TranscriptJsonCodec {

    /**
     * Gemini Structured Output JSON 텍스트를 [CallTranscript]로 파싱합니다.
     * 혹시 모델이 마크다운 코드블록(```json ... ```)을 감싸서 반환하더라도 안전하게 제거 후 파싱합니다.
     */
    fun parseGeminiTranscriptResponse(
        rawText: String,
        modelUsed: String,
        defaultSpeaker: String = "Speaker"
    ): CallTranscript {
        val cleaned = stripMarkdownCodeFence(rawText)
        val root = JSONObject(cleaned)

        val summary = root.optString("summary", "").trim()
        val keywords = mutableListOf<String>()
        root.optJSONArray("keywords")?.let { arr ->
            for (i in 0 until arr.length()) {
                val kw = arr.optString(i, "").trim()
                if (kw.isNotEmpty()) keywords.add(kw)
            }
        }

        val segments = mutableListOf<TranscriptSegment>()
        root.optJSONArray("segments")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val speaker = obj.optString("speaker", defaultSpeaker).trim().ifEmpty { defaultSpeaker }
                val startSec = parseStartSec(obj)
                val text = obj.optString("text", "").trim()
                if (text.isNotEmpty()) {
                    segments.add(
                        TranscriptSegment(
                            speaker = speaker,
                            startSec = startSec,
                            text = text
                        )
                    )
                }
            }
        }

        return CallTranscript(
            summary = summary,
            keywords = keywords,
            segments = segments,
            modelUsed = modelUsed,
            createdAtMillis = System.currentTimeMillis()
        )
    }

    fun encodeStoredAnalysis(analysis: StoredCallAnalysis): String {
        val root = JSONObject()
        val transcriptJson = JSONObject().apply {
            put("summary", analysis.transcript.summary)
            put("keywords", JSONArray(analysis.transcript.keywords))
            put("modelUsed", analysis.transcript.modelUsed)
            put("createdAtMillis", analysis.transcript.createdAtMillis)
            val segArr = JSONArray()
            analysis.transcript.segments.forEach { seg ->
                segArr.put(
                    JSONObject().apply {
                        put("speaker", seg.speaker)
                        put("startSec", seg.startSec)
                        put("text", seg.text)
                    }
                )
            }
            put("segments", segArr)
        }
        root.put("transcript", transcriptJson)

        val chatArr = JSONArray()
        analysis.chatHistory.forEach { msg ->
            chatArr.put(
                JSONObject().apply {
                    put("role", msg.role)
                    put("text", msg.text)
                    put("timestampMillis", msg.timestampMillis)
                }
            )
        }
        root.put("chatHistory", chatArr)
        return root.toString()
    }

    fun decodeStoredAnalysis(jsonString: String): StoredCallAnalysis {
        val root = JSONObject(jsonString)
        val tObj = root.getJSONObject("transcript")

        val keywords = mutableListOf<String>()
        tObj.optJSONArray("keywords")?.let { arr ->
            for (i in 0 until arr.length()) {
                val kw = arr.optString(i, "").trim()
                if (kw.isNotEmpty()) keywords.add(kw)
            }
        }

        val segments = mutableListOf<TranscriptSegment>()
        tObj.optJSONArray("segments")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                segments.add(
                    TranscriptSegment(
                        speaker = obj.optString("speaker", "Speaker"),
                        startSec = obj.optInt("startSec", 0).coerceAtLeast(0),
                        text = obj.optString("text", "")
                    )
                )
            }
        }

        val transcript = CallTranscript(
            summary = tObj.optString("summary", ""),
            keywords = keywords,
            segments = segments,
            modelUsed = tObj.optString("modelUsed", DEFAULT_GEMINI_MODEL),
            createdAtMillis = tObj.optLong("createdAtMillis", 0L)
        )

        val chatHistory = mutableListOf<AiChatMessage>()
        root.optJSONArray("chatHistory")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                chatHistory.add(
                    AiChatMessage(
                        role = obj.optString("role", "user"),
                        text = obj.optString("text", ""),
                        timestampMillis = obj.optLong("timestampMillis", 0L)
                    )
                )
            }
        }

        return StoredCallAnalysis(
            transcript = transcript,
            chatHistory = chatHistory
        )
    }

    /**
     * 대본을 후속 질문용 컨텍스트 문자열로 직렬화합니다.
     */
    fun formatTranscriptForPrompt(
        transcript: CallTranscript,
        summaryHeader: String = "[Call Summary]",
        transcriptHeader: String = "[Full Transcript]"
    ): String {
        val sb = StringBuilder()
        if (transcript.summary.isNotBlank()) {
            sb.appendLine(summaryHeader)
            sb.appendLine(transcript.summary)
            sb.appendLine()
        }
        sb.appendLine(transcriptHeader)
        transcript.segments.forEach { seg ->
            val min = seg.startSec / 60
            val sec = seg.startSec % 60
            sb.appendLine(String.format(Locale.US, "[%02d:%02d] %s: %s", min, sec, seg.speaker, seg.text))
        }
        return sb.toString().trim()
    }

    internal fun stripMarkdownCodeFence(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        if (firstNewline == -1) return trimmed
        val withoutOpen = trimmed.substring(firstNewline + 1)
        val lastFence = withoutOpen.lastIndexOf("```")
        return if (lastFence != -1) {
            withoutOpen.substring(0, lastFence).trim()
        } else {
            withoutOpen.trim()
        }
    }

    private fun parseStartSec(obj: JSONObject): Int {
        val raw = obj.opt("startSec") ?: return 0
        return when (raw) {
            is Number -> raw.toInt().coerceAtLeast(0)
            is String -> parseTimeStringToSeconds(raw)
            else -> 0
        }
    }

    internal fun parseTimeStringToSeconds(value: String): Int {
        val trimmed = value.trim()
        trimmed.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        val parts = trimmed.split(":").mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]).coerceAtLeast(0)
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]).coerceAtLeast(0)
            else -> 0
        }
    }
}
