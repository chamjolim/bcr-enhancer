package com.chamjolim.bcrenhancer.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.chamjolim.bcrenhancer.LocaleHelper
import com.chamjolim.bcrenhancer.R
import com.chamjolim.bcrenhancer.RealCallLogItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

sealed class GeminiResult<out T> {
    data class Success<T>(val data: T) : GeminiResult<T>()
    data class Error(val message: String, val isAuthError: Boolean = false) : GeminiResult<Nothing>()
}

data class ConnectionTestInfo(
    val modelName: String,
    val displayName: String
)

private data class UploadedRemoteFile(
    val name: String,
    val uri: String,
    val mimeType: String,
    val state: String
)

/**
 * Gemini REST API 클라이언트 (BYOK 전용)
 * - 모든 오디오 전사는 Files API(Resumable Upload)로 단일화
 * - 전사 완료/실패/취소 직후 원격 파일을 즉시 DELETE하며, 실패 대비 로컬 정리 큐를 함께 유지
 * - 대본은 원어 그대로 전사하고, 요약/키워드/라벨은 현재 앱 언어(Locale)에 맞춰 자동 생성
 * - 후속 질문은 로컬 캐싱된 대본 텍스트 기반으로 처리하여 토큰 비용과 48시간 만료 문제를 해결
 */
object GeminiService {
    private const val BASE_URL = "https://generativelanguage.googleapis.com"
    private const val API_VERSION = "v1beta"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    /**
     * 설정된 API 키와 모델 별칭(예: gemini-flash-lite-latest)의 유효성을 0토큰으로 검증합니다.
     */
    suspend fun testConnection(
        context: Context,
        apiKey: String,
        model: String
    ): GeminiResult<ConnectionTestInfo> = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        val trimmedModel = model.trim().ifEmpty { DEFAULT_GEMINI_MODEL }
        if (trimmedKey.isEmpty()) {
            return@withContext GeminiResult.Error(
                context.getString(R.string.gemini_error_enter_api_key),
                isAuthError = true
            )
        }

        try {
            val request = Request.Builder()
                .url("$BASE_URL/$API_VERSION/models/$trimmedModel")
                .header("x-goog-api-key", trimmedKey)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    val resolvedName = json.optString("name", trimmedModel).removePrefix("models/")
                    val displayName = json.optString("displayName", resolvedName)
                    GeminiResult.Success(ConnectionTestInfo(resolvedName, displayName))
                } else {
                    parseHttpError(context, response.code, bodyStr)
                }
            }
        } catch (e: Exception) {
            val detail = e.localizedMessage ?: context.getString(R.string.gemini_error_network_fallback)
            GeminiResult.Error(context.getString(R.string.gemini_error_network, detail))
        }
    }

    /**
     * 앱 시작 시 이전에 삭제하지 못한 원격 파일이 있으면 정리합니다.
     */
    suspend fun cleanupPendingRemoteFiles(context: Context) = withContext(Dispatchers.IO) {
        val apiKey = AiPreferencesStore.getApiKey(context)
        if (apiKey.isBlank()) return@withContext

        val pending = AiPreferencesStore.getPendingRemoteDeletes(context)
        for (remoteName in pending) {
            if (deleteRemoteFile(apiKey, remoteName)) {
                AiPreferencesStore.removePendingRemoteDelete(context, remoteName)
            }
        }
    }

    /**
     * 오디오 파일을 Files API로 업로드 → Structured Output으로 전체 대본/요약 JSON 추출 → 즉시 원격 파일 삭제
     */
    suspend fun transcribeCallAudio(
        context: Context,
        audioUri: Uri,
        callLog: RealCallLogItem,
        onStatusUpdate: (String) -> Unit = {}
    ): GeminiResult<CallTranscript> = withContext(Dispatchers.IO) {
        val apiKey = AiPreferencesStore.getApiKey(context)
        if (apiKey.isBlank()) {
            return@withContext GeminiResult.Error(
                context.getString(R.string.gemini_error_missing_api_key),
                isAuthError = true
            )
        }
        val model = AiPreferencesStore.getModel(context)

        var tempFile: File? = null
        var remoteFileName: String? = null

        try {
            withContext(Dispatchers.Main) {
                onStatusUpdate(context.getString(R.string.gemini_status_preparing))
            }
            val (mimeType, displayName) = resolveMimeTypeAndName(context, audioUri)
            tempFile = copyUriToTempFile(context, audioUri)
                ?: return@withContext GeminiResult.Error(context.getString(R.string.gemini_error_read_audio))

            if (tempFile.length() == 0L) {
                return@withContext GeminiResult.Error(context.getString(R.string.gemini_error_empty_audio))
            }

            withContext(Dispatchers.Main) {
                onStatusUpdate(context.getString(R.string.gemini_status_uploading))
            }
            val uploaded = uploadViaFilesApi(context, apiKey, tempFile, mimeType, displayName)
            remoteFileName = uploaded.name

            // 앱 비정상 종료 대비: 업로드 직후 삭제 대기 큐에 기록
            AiPreferencesStore.addPendingRemoteDelete(context, uploaded.name)

            if (uploaded.state == "PROCESSING") {
                withContext(Dispatchers.Main) {
                    onStatusUpdate(context.getString(R.string.gemini_status_processing))
                }
                waitUntilFileActive(context, apiKey, uploaded.name)
            }

            withContext(Dispatchers.Main) {
                onStatusUpdate(context.getString(R.string.gemini_status_transcribing))
            }
            val uiLanguageName = LocaleHelper.getActiveLanguageNameForPrompt(context)
            val rawJsonText = requestStructuredTranscription(
                context = context,
                apiKey = apiKey,
                model = model,
                fileUri = uploaded.uri,
                mimeType = uploaded.mimeType,
                callLog = callLog,
                uiLanguageName = uiLanguageName
            )

            val transcript = TranscriptJsonCodec.parseGeminiTranscriptResponse(
                rawText = rawJsonText,
                modelUsed = model,
                defaultSpeaker = context.getString(R.string.default_speaker_label)
            )
            GeminiResult.Success(transcript)
        } catch (e: GeminiApiException) {
            GeminiResult.Error(e.userMessage, isAuthError = e.isAuthError)
        } catch (e: Exception) {
            val detail = e.localizedMessage ?: context.getString(R.string.gemini_error_unknown)
            GeminiResult.Error(context.getString(R.string.gemini_error_transcribe_generic, detail))
        } finally {
            tempFile?.delete()

            val nameToDelete = remoteFileName
            if (nameToDelete != null) {
                withContext(NonCancellable + Dispatchers.IO) {
                    if (deleteRemoteFile(apiKey, nameToDelete)) {
                        AiPreferencesStore.removePendingRemoteDelete(context, nameToDelete)
                    }
                }
            }
        }
    }

    /**
     * 로컬에 캐싱된 대본 텍스트와 이전 채팅 이력을 컨텍스트로 후속 질문에 답변합니다.
     */
    suspend fun askFollowUpQuestion(
        context: Context,
        callLog: RealCallLogItem,
        transcript: CallTranscript,
        chatHistory: List<AiChatMessage>,
        userQuestion: String
    ): GeminiResult<String> = withContext(Dispatchers.IO) {
        val apiKey = AiPreferencesStore.getApiKey(context)
        if (apiKey.isBlank()) {
            return@withContext GeminiResult.Error(
                context.getString(R.string.gemini_error_missing_api_key),
                isAuthError = true
            )
        }
        val model = AiPreferencesStore.getModel(context)
        val uiLanguageName = LocaleHelper.getActiveLanguageNameForPrompt(context)

        try {
            val transcriptText = TranscriptJsonCodec.formatTranscriptForPrompt(transcript)
            val directionLabel = if (callLog.isIncoming) "Incoming" else "Outgoing"
            val systemPrompt = buildString {
                appendLine("You are a helpful call-recording analysis assistant.")
                appendLine("Answer the user's question accurately and concisely using ONLY the call metadata and transcript below.")
                appendLine("Rules:")
                appendLine("1. Reply in the same language as the user's question (default to $uiLanguageName if unclear).")
                appendLine("2. Present key details such as bank account numbers, phone numbers, amounts, dates, times, and addresses clearly.")
                appendLine("3. When referencing a specific part of the call, include its [MM:SS] timestamp.")
                appendLine("4. Never guess or fabricate facts not present in the transcript; clearly state when something cannot be verified from the transcript.")
                appendLine()
                appendLine("[Call Info]")
                appendLine("- Counterpart: ${callLog.name} ${if (callLog.phoneNumber.isNotEmpty()) "(${callLog.phoneNumber})" else ""}")
                appendLine("- Date & Direction: ${callLog.dateString} ($directionLabel)")
                appendLine()
                append(transcriptText)
            }

            val contentsArray = JSONArray()
            chatHistory.takeLast(20).forEach { msg ->
                contentsArray.put(
                    JSONObject().apply {
                        put("role", if (msg.role == "model") "model" else "user")
                        put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
                    }
                )
            }
            contentsArray.put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", userQuestion)))
                }
            )

            val payload = JSONObject().apply {
                put(
                    "system_instruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                )
                put("contents", contentsArray)
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("temperature", 0.2)
                    }
                )
            }

            val request = Request.Builder()
                .url("$BASE_URL/$API_VERSION/models/$model:generateContent")
                .header("x-goog-api-key", apiKey)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext parseHttpError(context, response.code, bodyStr)
                }
                val answer = extractTextFromGenerateContent(context, bodyStr)
                GeminiResult.Success(answer)
            }
        } catch (e: GeminiApiException) {
            GeminiResult.Error(e.userMessage, isAuthError = e.isAuthError)
        } catch (e: Exception) {
            val detail = e.localizedMessage ?: context.getString(R.string.gemini_error_unknown)
            GeminiResult.Error(context.getString(R.string.gemini_error_question_generic, detail))
        }
    }

    private fun uploadViaFilesApi(
        context: Context,
        apiKey: String,
        file: File,
        mimeType: String,
        displayName: String
    ): UploadedRemoteFile {
        val metadataJson = JSONObject().put(
            "file",
            JSONObject().put("display_name", displayName.take(120))
        ).toString()

        val startRequest = Request.Builder()
            .url("$BASE_URL/upload/$API_VERSION/files")
            .header("x-goog-api-key", apiKey)
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", file.length().toString())
            .header("X-Goog-Upload-Header-Content-Type", mimeType)
            .post(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val uploadUrl = client.newCall(startRequest).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw toApiException(
                    context,
                    response.code,
                    bodyStr,
                    context.getString(R.string.gemini_error_upload_start)
                )
            }
            response.header("X-Goog-Upload-URL")
                ?: throw GeminiApiException(context.getString(R.string.gemini_error_upload_url_missing))
        }

        val uploadRequest = Request.Builder()
            .url(uploadUrl)
            .header("X-Goog-Upload-Offset", "0")
            .header("X-Goog-Upload-Command", "upload, finalize")
            .post(file.asRequestBody(mimeType.toMediaType()))
            .build()

        return client.newCall(uploadRequest).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw toApiException(
                    context,
                    response.code,
                    bodyStr,
                    context.getString(R.string.gemini_error_upload_failed)
                )
            }
            val root = JSONObject(bodyStr)
            val fileObj = root.optJSONObject("file") ?: root
            val name = fileObj.optString("name", "")
            val uri = fileObj.optString("uri", "")
            val returnedMime = fileObj.optString("mimeType", mimeType)
            val state = fileObj.optString("state", "ACTIVE")
            if (name.isBlank() || uri.isBlank()) {
                throw GeminiApiException(context.getString(R.string.gemini_error_upload_parse))
            }
            UploadedRemoteFile(name = name, uri = uri, mimeType = returnedMime, state = state)
        }
    }

    private suspend fun waitUntilFileActive(context: Context, apiKey: String, remoteFileName: String) {
        val normalizedPath = remoteFileName.removePrefix("/")
        repeat(40) {
            delay(1500)
            val request = Request.Builder()
                .url("$BASE_URL/$API_VERSION/$normalizedPath")
                .header("x-goog-api-key", apiKey)
                .get()
                .build()

            val state = client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw toApiException(
                        context,
                        response.code,
                        bodyStr,
                        context.getString(R.string.gemini_error_file_status)
                    )
                }
                val json = JSONObject(bodyStr)
                val fileObj = json.optJSONObject("file") ?: json
                fileObj.optString("state", "ACTIVE")
            }

            when (state) {
                "ACTIVE" -> return
                "FAILED" -> throw GeminiApiException(context.getString(R.string.gemini_error_file_processing_failed))
            }
        }
        throw GeminiApiException(context.getString(R.string.gemini_error_file_processing_timeout))
    }

    private fun requestStructuredTranscription(
        context: Context,
        apiKey: String,
        model: String,
        fileUri: String,
        mimeType: String,
        callLog: RealCallLogItem,
        uiLanguageName: String
    ): String {
        val directionLabel = if (callLog.isIncoming) "Incoming call" else "Outgoing call"
        val prompt = buildString {
            appendLine("Transcribe the attached phone call recording completely from start to finish and return the result strictly in JSON.")
            appendLine()
            appendLine("[Call Metadata]")
            appendLine("- Call type: $directionLabel")
            appendLine("- Counterpart display name: ${callLog.name}")
            appendLine()
            appendLine("[Rules]")
            appendLine("1. Put every spoken utterance in chronological order inside the `segments` array without omitting anything.")
            appendLine("2. Transcribe each utterance's `text` verbatim in the exact original language(s) spoken in the audio. Do NOT translate the spoken conversation.")
            appendLine("3. Identify speakers consistently in `speaker`. Write generic speaker labels (e.g., Speaker 1 / Speaker 2, or Me / Counterpart if clearly distinguishable) in $uiLanguageName (you may also use '${callLog.name}' if appropriate).")
            appendLine("4. Set `startSec` to the approximate start timestamp of each utterance as an integer number of seconds.")
            appendLine("5. Preserve all numbers and proper nouns verbatim (bank account numbers, phone numbers, monetary amounts, dates, meeting times, addresses).")
            appendLine("6. Write `summary` as a concise 2-3 sentence summary of the call in $uiLanguageName.")
            appendLine("7. Write `keywords` as 3-6 key topic tags in $uiLanguageName.")
        }

        val responseSchema = buildTranscriptResponseSchema()
        val parts = JSONArray()
            .put(
                JSONObject().put(
                    "file_data",
                    JSONObject()
                        .put("mime_type", mimeType)
                        .put("file_uri", fileUri)
                )
            )
            .put(JSONObject().put("text", prompt))

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", parts)
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.1)
                    put("responseMimeType", "application/json")
                    put("responseSchema", responseSchema)
                }
            )
        }

        val request = Request.Builder()
            .url("$BASE_URL/$API_VERSION/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return client.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw toApiException(
                    context,
                    response.code,
                    bodyStr,
                    context.getString(R.string.gemini_error_transcription_request)
                )
            }
            extractTextFromGenerateContent(context, bodyStr)
        }
    }

    internal fun buildTranscriptResponseSchema(): JSONObject {
        val segmentProperties = JSONObject().apply {
            put("speaker", JSONObject().put("type", "STRING"))
            put("startSec", JSONObject().put("type", "INTEGER"))
            put("text", JSONObject().put("type", "STRING"))
        }
        val segmentSchema = JSONObject().apply {
            put("type", "OBJECT")
            put("properties", segmentProperties)
            put("required", JSONArray().put("speaker").put("startSec").put("text"))
        }
        val rootProperties = JSONObject().apply {
            put("summary", JSONObject().put("type", "STRING"))
            put(
                "keywords",
                JSONObject()
                    .put("type", "ARRAY")
                    .put("items", JSONObject().put("type", "STRING"))
            )
            put(
                "segments",
                JSONObject()
                    .put("type", "ARRAY")
                    .put("items", segmentSchema)
            )
        }
        return JSONObject().apply {
            put("type", "OBJECT")
            put("properties", rootProperties)
            put("required", JSONArray().put("summary").put("keywords").put("segments"))
        }
    }

    private fun deleteRemoteFile(apiKey: String, remoteFileName: String): Boolean {
        return try {
            val normalizedPath = remoteFileName.removePrefix("/")
            val request = Request.Builder()
                .url("$BASE_URL/$API_VERSION/$normalizedPath")
                .header("x-goog-api-key", apiKey)
                .delete()
                .build()

            client.newCall(request).execute().use { response ->
                response.isSuccessful || response.code == 404
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun extractTextFromGenerateContent(context: Context, bodyStr: String): String {
        val root = JSONObject(bodyStr)
        val candidates = root.optJSONArray("candidates")
            ?: throw GeminiApiException(context.getString(R.string.gemini_error_empty_response))
        if (candidates.length() == 0) {
            val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason", "")
            throw GeminiApiException(
                if (!blockReason.isNullOrBlank()) {
                    context.getString(R.string.gemini_error_blocked_safety, blockReason)
                } else {
                    context.getString(R.string.gemini_error_no_candidates)
                }
            )
        }

        val firstCandidate = candidates.getJSONObject(0)
        val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts")
            ?: throw GeminiApiException(context.getString(R.string.gemini_error_no_text))

        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) sb.append(text)
        }

        val result = sb.toString().trim()
        if (result.isEmpty()) {
            throw GeminiApiException(context.getString(R.string.gemini_error_blank_text))
        }
        return result
    }

    private fun copyUriToTempFile(context: Context, uri: Uri): File? {
        val tempFile = File.createTempFile("gemini_audio_", ".tmp", context.cacheDir)
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: run {
                tempFile.delete()
                return null
            }
            input.use { inStream ->
                tempFile.outputStream().use { outStream ->
                    inStream.copyTo(outStream, bufferSize = 64 * 1024)
                }
            }
            tempFile
        } catch (_: IOException) {
            tempFile.delete()
            null
        }
    }

    private fun resolveMimeTypeAndName(context: Context, uri: Uri): Pair<String, String> {
        var displayName = "call_recording"
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx != -1) {
                        displayName = cursor.getString(idx) ?: displayName
                    }
                }
            }
        } catch (_: Exception) {
        }

        val resolverMime = context.contentResolver.getType(uri)
        val mimeType = if (!resolverMime.isNullOrBlank() && resolverMime.startsWith("audio/")) {
            resolverMime
        } else {
            inferAudioMimeFromFilename(displayName)
        }
        return mimeType to displayName
    }

    internal fun inferAudioMimeFromFilename(filename: String): String {
        return when (filename.substringAfterLast('.', "").lowercase(Locale.US)) {
            "ogg", "oga", "opus" -> "audio/ogg"
            "m4a", "mp4" -> "audio/mp4"
            "aac" -> "audio/aac"
            "mp3" -> "audio/mp3"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "amr" -> "audio/amr"
            "3gp", "3gpp" -> "audio/3gpp"
            "webm" -> "audio/webm"
            else -> "audio/mp4"
        }
    }

    private fun parseHttpError(context: Context, code: Int, bodyStr: String): GeminiResult.Error {
        val ex = toApiException(context, code, bodyStr, context.getString(R.string.gemini_error_request_failed))
        return GeminiResult.Error(ex.userMessage, isAuthError = ex.isAuthError)
    }

    private fun toApiException(context: Context, code: Int, bodyStr: String, prefix: String): GeminiApiException {
        val apiMsg = try {
            JSONObject(bodyStr).optJSONObject("error")?.optString("message", "") ?: ""
        } catch (_: Exception) {
            ""
        }

        val isAuth = (code == 400 && apiMsg.contains("API key", ignoreCase = true)) ||
            code == 401 || code == 403

        val friendlyMessage = when {
            isAuth -> context.getString(R.string.gemini_error_invalid_api_key)
            code == 404 -> context.getString(R.string.gemini_error_model_not_found, apiMsg)
            code == 429 -> context.getString(R.string.gemini_error_quota_exceeded)
            apiMsg.isNotBlank() -> "$prefix ($code): $apiMsg"
            else -> "$prefix (HTTP $code)"
        }
        return GeminiApiException(friendlyMessage, isAuthError = isAuth)
    }

    private class GeminiApiException(
        val userMessage: String,
        val isAuthError: Boolean = false
    ) : Exception(userMessage)
}
