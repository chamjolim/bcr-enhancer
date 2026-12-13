package com.chamjolim.bcrenhancer.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiModelsTest {

    @Test
    fun parseGeminiTranscriptResponse_parsesCleanJson() {
        val raw = """
            {
              "summary": "내일 오후 3시에 만나기로 하고 계좌번호를 공유함.",
              "keywords": ["약속", "계좌번호", "입금"],
              "segments": [
                { "speaker": "화자 1", "startSec": 0, "text": "여보세요?" },
                { "speaker": "화자 2", "startSec": 4, "text": "내일 오후 3시 강남역에서 봬요." },
                { "speaker": "화자 1", "startSec": 12, "text": "계좌는 110-123-456789 입니다." }
              ]
            }
        """.trimIndent()

        val result = TranscriptJsonCodec.parseGeminiTranscriptResponse(raw, DEFAULT_GEMINI_MODEL)
        assertEquals("내일 오후 3시에 만나기로 하고 계좌번호를 공유함.", result.summary)
        assertEquals(listOf("약속", "계좌번호", "입금"), result.keywords)
        assertEquals(3, result.segments.size)
        assertEquals("화자 2", result.segments[1].speaker)
        assertEquals(4, result.segments[1].startSec)
        assertEquals("계좌는 110-123-456789 입니다.", result.segments[2].text)
        assertEquals(DEFAULT_GEMINI_MODEL, result.modelUsed)
    }

    @Test
    fun parseGeminiTranscriptResponse_handlesMarkdownFenceAndStringTimestamp() {
        val raw = """
            ```json
            {
              "summary": "테스트 요약",
              "keywords": ["테스트"],
              "segments": [
                { "speaker": "나", "startSec": "01:25", "text": "확인했습니다." }
              ]
            }
            ```
        """.trimIndent()

        val result = TranscriptJsonCodec.parseGeminiTranscriptResponse(raw, "gemini-flash-lite-latest")
        assertEquals(1, result.segments.size)
        assertEquals(85, result.segments[0].startSec)
    }

    @Test
    fun encodeAndDecodeStoredAnalysis_roundTripPreservesTranscriptAndChat() {
        val original = StoredCallAnalysis(
            transcript = CallTranscript(
                summary = "요약 내용",
                keywords = listOf("일정", "계약"),
                segments = listOf(
                    TranscriptSegment("나", 0, "안녕하세요"),
                    TranscriptSegment("상대방", 5, "네 안녕하세요")
                ),
                modelUsed = DEFAULT_GEMINI_MODEL,
                createdAtMillis = 1700000000000L
            ),
            chatHistory = listOf(
                AiChatMessage("user", "계좌번호 알려줘", 1700000001000L),
                AiChatMessage("model", "대본에서 계좌번호를 찾을 수 없습니다.", 1700000002000L)
            )
        )

        val encoded = TranscriptJsonCodec.encodeStoredAnalysis(original)
        val decoded = TranscriptJsonCodec.decodeStoredAnalysis(encoded)

        assertEquals(original, decoded)
    }

    @Test
    fun buildTranscriptResponseSchema_containsRequiredFields() {
        val schema = GeminiService.buildTranscriptResponseSchema()
        assertEquals("OBJECT", schema.getString("type"))
        val props = schema.getJSONObject("properties")
        assertTrue(props.has("summary"))
        assertTrue(props.has("keywords"))
        assertTrue(props.has("segments"))
    }

    @Test
    fun inferAudioMimeFromFilename_mapsCommonBcrExtensions() {
        assertEquals("audio/ogg", GeminiService.inferAudioMimeFromFilename("20260101_IN.ogg"))
        assertEquals("audio/ogg", GeminiService.inferAudioMimeFromFilename("20260101_IN.opus"))
        assertEquals("audio/mp4", GeminiService.inferAudioMimeFromFilename("20260101_OUT.m4a"))
        assertEquals("audio/wav", GeminiService.inferAudioMimeFromFilename("20260101_OUT.wav"))
        assertEquals("audio/flac", GeminiService.inferAudioMimeFromFilename("20260101_OUT.flac"))
    }
}
