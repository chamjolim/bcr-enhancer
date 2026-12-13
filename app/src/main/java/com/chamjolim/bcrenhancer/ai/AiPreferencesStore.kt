package com.chamjolim.bcrenhancer.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 사용자의 Gemini API 키(Android Keystore AES-GCM 암호화), 선택 모델,
 * 그리고 삭제 재시도가 필요한 원격 Gemini 파일 목록을 안전하게 관리합니다.
 */
object AiPreferencesStore {
    private const val SECRETS_PREFS_NAME = "BCR_AI_SECRETS"
    private const val APP_PREFS_NAME = "BCR_PREFS"

    private const val KEY_ALIAS = "bcr_enhancer_gemini_api_key_aes"
    private const val KEY_ENCRYPTED_API_KEY = "GEMINI_API_KEY_ENC"
    private const val KEY_API_KEY_IV = "GEMINI_API_KEY_IV"

    private const val KEY_GEMINI_MODEL = "GEMINI_MODEL"
    private const val KEY_PENDING_REMOTE_DELETES = "PENDING_GEMINI_FILE_DELETES"

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun saveApiKey(context: Context, rawApiKey: String) {
        val trimmed = rawApiKey.trim()
        val prefs = context.getSharedPreferences(SECRETS_PREFS_NAME, Context.MODE_PRIVATE)
        if (trimmed.isEmpty()) {
            prefs.edit {
                remove(KEY_ENCRYPTED_API_KEY)
                remove(KEY_API_KEY_IV)
            }
            return
        }

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encryptedBytes = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val ivBytes = cipher.iv

        prefs.edit {
            putString(KEY_ENCRYPTED_API_KEY, Base64.encodeToString(encryptedBytes, Base64.NO_WRAP))
            putString(KEY_API_KEY_IV, Base64.encodeToString(ivBytes, Base64.NO_WRAP))
        }
    }

    fun getApiKey(context: Context): String {
        val prefs = context.getSharedPreferences(SECRETS_PREFS_NAME, Context.MODE_PRIVATE)
        val encBase64 = prefs.getString(KEY_ENCRYPTED_API_KEY, null) ?: return ""
        val ivBase64 = prefs.getString(KEY_API_KEY_IV, null) ?: return ""
        return try {
            val encryptedBytes = Base64.decode(encBase64, Base64.NO_WRAP)
            val ivBytes = Base64.decode(ivBase64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, ivBytes))
            String(cipher.doFinal(encryptedBytes), Charsets.UTF_8)
        } catch (_: Exception) {
            // 키스토어가 초기화되었거나 복호화에 실패한 경우 손상된 값 정리
            prefs.edit {
                remove(KEY_ENCRYPTED_API_KEY)
                remove(KEY_API_KEY_IV)
            }
            ""
        }
    }

    fun hasApiKey(context: Context): Boolean = getApiKey(context).isNotBlank()

    fun saveModel(context: Context, modelName: String) {
        val normalized = modelName.trim().ifEmpty { DEFAULT_GEMINI_MODEL }
        context.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_GEMINI_MODEL, normalized)
        }
    }

    fun getModel(context: Context): String {
        val saved = context.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_GEMINI_MODEL, DEFAULT_GEMINI_MODEL)
        return saved?.trim()?.ifEmpty { DEFAULT_GEMINI_MODEL } ?: DEFAULT_GEMINI_MODEL
    }

    fun addPendingRemoteDelete(context: Context, remoteFileName: String) {
        if (remoteFileName.isBlank()) return
        val prefs = context.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_PENDING_REMOTE_DELETES, emptySet())?.toMutableSet() ?: mutableSetOf()
        current.add(remoteFileName)
        prefs.edit { putStringSet(KEY_PENDING_REMOTE_DELETES, current) }
    }

    fun removePendingRemoteDelete(context: Context, remoteFileName: String) {
        val prefs = context.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_PENDING_REMOTE_DELETES, emptySet())?.toMutableSet() ?: return
        if (current.remove(remoteFileName)) {
            prefs.edit { putStringSet(KEY_PENDING_REMOTE_DELETES, current) }
        }
    }

    fun getPendingRemoteDeletes(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_PENDING_REMOTE_DELETES, emptySet())?.toSet() ?: emptySet()
    }
}
