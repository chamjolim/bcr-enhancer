package com.chamjolim.bcrenhancer.ai

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * 각 통화 녹음 파일의 AI 전사 결과(JSON)와 후속 질문 채팅 이력을
 * 앱 내부 저장소(filesDir/transcripts/)에 영구 캐싱합니다.
 */
object TranscriptCacheStore {
    private const val DIR_NAME = "transcripts"

    private fun cacheDir(context: Context): File {
        val dir = File(context.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun fileFor(context: Context, callId: String): File {
        return File(cacheDir(context), "${sha256Hex(callId)}.json")
    }

    fun hasTranscript(context: Context, callId: String): Boolean {
        val file = fileFor(context, callId)
        return file.exists() && file.length() > 0L
    }

    fun load(context: Context, callId: String): StoredCallAnalysis? {
        val file = fileFor(context, callId)
        if (!file.exists()) return null
        return try {
            TranscriptJsonCodec.decodeStoredAnalysis(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    fun save(context: Context, callId: String, analysis: StoredCallAnalysis) {
        val file = fileFor(context, callId)
        val tmpFile = File(file.parentFile, "${file.name}.tmp")
        tmpFile.writeText(TranscriptJsonCodec.encodeStoredAnalysis(analysis), Charsets.UTF_8)
        if (!tmpFile.renameTo(file)) {
            file.writeText(tmpFile.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmpFile.delete()
        }
    }

    fun delete(context: Context, callId: String) {
        val file = fileFor(context, callId)
        if (file.exists()) file.delete()
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
