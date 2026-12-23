package id.mola.galery.data

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.FileProvider
import id.mola.galery.model.MediaItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object MolaCodeSession {
    @Volatile
    var vaultKey: ByteArray? = null
        private set

    val unlocked: Boolean get() = vaultKey != null

    private val mutableAutoLockGeneration = MutableStateFlow(0)
    val autoLockGeneration: StateFlow<Int> = mutableAutoLockGeneration

    private val mutableUnlockGeneration = MutableStateFlow(0)
    val unlockGeneration: StateFlow<Int> = mutableUnlockGeneration

    private val handler = Handler(Looper.getMainLooper())
    private var resumedActivities = 0
    private var backgroundedAtMs = 0L
    private var pendingLock: Runnable? = null

    fun unlock(key: ByteArray) {
        lock()
        vaultKey = key.copyOf()
        mutableUnlockGeneration.value++
    }

    fun lock() {
        vaultKey?.fill(0)
        vaultKey = null
    }

    private fun autoLock(context: Context) {
        lock()
        mutableAutoLockGeneration.value++
        val appContext = context.applicationContext
        Thread {
            runCatching { MolaVault.clearDecryptedCache(appContext) }
        }.start()
    }

    fun onActivityResumed(context: Context) {
        resumedActivities++
        pendingLock?.let { handler.removeCallbacks(it) }
        pendingLock = null
        val backgroundedAt = backgroundedAtMs
        backgroundedAtMs = 0L
        if (backgroundedAt <= 0L || !MolaCode.autoLockEnabled(context)) return
        val delaySeconds = MolaCode.autoLockSeconds(context)
        if (delaySeconds < 0) return
        val elapsedMs = SystemClock.elapsedRealtime() - backgroundedAt
        if (elapsedMs >= delaySeconds * 1000L) {
            autoLock(context)
        }
    }

    fun onActivityStopped(context: Context) {
        resumedActivities = (resumedActivities - 1).coerceAtLeast(0)
        if (resumedActivities > 0) return
        backgroundedAtMs = SystemClock.elapsedRealtime()
        if (!MolaCode.autoLockEnabled(context)) return
        val delaySeconds = MolaCode.autoLockSeconds(context)
        when {
            delaySeconds < 0 -> Unit
            delaySeconds == 0 -> autoLock(context)
            else -> {
                val appContext = context.applicationContext
                val runnable = Runnable {
                    pendingLock = null
                    if (resumedActivities == 0) autoLock(appContext)
                }
                pendingLock = runnable
                handler.postDelayed(runnable, delaySeconds * 1000L)
            }
        }
    }
}

object MolaCode {
    private val mutableCodeGeneration = MutableStateFlow(0)
    val codeGeneration: StateFlow<Int> = mutableCodeGeneration

    private const val ITERATIONS = 210000
    private const val PREF_SALT = "mola_code_salt"
    private const val PREF_WRAPPED_KEY = "mola_code_wrapped_key"
    private const val PREF_KEYSTORE_WRAPPED_KEY = "mola_code_keystore_wrapped_key"
    private const val PREF_KEYSTORE_ALIAS = "mola_code_keystore_alias"
    private const val PREF_ITERATIONS = "mola_code_iterations"
    private const val KEYSTORE_ALIAS = "mola_code_vault_wrap"
    private const val KEYSTORE_TEE_ALIAS = "mola_code_vault_wrap_tee"

    fun prefs(context: Context) =
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)

    fun hasCode(context: Context): Boolean {
        val prefs = prefs(context)
        return prefs.contains(PREF_SALT) &&
            (prefs.contains(PREF_WRAPPED_KEY) || prefs.contains(PREF_KEYSTORE_WRAPPED_KEY))
    }

    fun appLockEnabled(context: Context): Boolean =
        hasCode(context) && prefs(context).getBoolean("mola_code_app", false)

    fun hiddenLockEnabled(context: Context): Boolean =
        hasCode(context) && prefs(context).getBoolean("mola_code_hidden", false)

    fun trashLockEnabled(context: Context): Boolean =
        hasCode(context) && prefs(context).getBoolean("mola_code_trash", false)

    fun encryptionEnabled(context: Context): Boolean =
        hasCode(context) && prefs(context).getBoolean("mola_code_encrypt", true)

    fun autoLockEnabled(context: Context): Boolean =
        hasCode(context) && prefs(context).getBoolean(
            "mola_code_auto_lock_enabled",
            autoLockSeconds(context) >= 0
        )

    fun setAutoLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean("mola_code_auto_lock_enabled", enabled)
            .apply()
    }

    fun autoLockSeconds(context: Context): Int =
        prefs(context).getInt("mola_code_auto_lock_seconds", 0)

    fun setAutoLockSeconds(context: Context, seconds: Int) {
        prefs(context).edit()
            .putInt("mola_code_auto_lock_seconds", seconds)
            .apply()
    }

    private fun deriveKek(code: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(code.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun wrapKey(kek: ByteArray, vaultKey: ByteArray): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(kek, "AES"),
            GCMParameterSpec(128, iv)
        )
        cipher.updateAAD("MolaCodeVaultKeyV1".toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(vaultKey)
        return Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }

    private fun unwrapKey(kek: ByteArray, wrapped: String): ByteArray? = runCatching {
        val bytes = Base64.decode(wrapped, Base64.NO_WRAP)
        val iv = bytes.copyOfRange(0, 12)
        val encrypted = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(kek, "AES"),
            GCMParameterSpec(128, iv)
        )
        cipher.updateAAD("MolaCodeVaultKeyV1".toByteArray(Charsets.UTF_8))
        cipher.doFinal(encrypted)
    }.getOrNull()

    private fun keyStore(): KeyStore =
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun existingKeystoreKey(alias: String): SecretKey? =
        (keyStore().getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey

    private fun generateKeystoreKey(alias: String): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(spec)
        return generator.generateKey()
    }

    private fun keystoreKey(alias: String): SecretKey =
        existingKeystoreKey(alias) ?: generateKeystoreKey(alias)

    private fun keystoreWrap(codeWrapped: String, alias: String): String? = runCatching {
        val plain = Base64.decode(codeWrapped, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey(alias))
        cipher.updateAAD("MolaCodeKeystoreWrapV1".toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(plain)
        Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }.getOrNull()

    private fun keystoreUnwrap(keystoreWrapped: String, alias: String): String? = runCatching {
        val key = existingKeystoreKey(alias) ?: return null
        val bytes = Base64.decode(keystoreWrapped, Base64.NO_WRAP)
        val iv = bytes.copyOfRange(0, 12)
        val encrypted = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD("MolaCodeKeystoreWrapV1".toByteArray(Charsets.UTF_8))
        Base64.encodeToString(cipher.doFinal(encrypted), Base64.NO_WRAP)
    }.getOrNull()

    private fun deleteKeystoreKey(alias: String) {
        runCatching {
            val store = keyStore()
            if (store.containsAlias(alias)) store.deleteEntry(alias)
        }
    }

    private fun deleteAllKeystoreKeys() {
        deleteKeystoreKey(KEYSTORE_ALIAS)
        deleteKeystoreKey(KEYSTORE_TEE_ALIAS)
    }

    private fun migrateToKeystore(
        context: Context,
        codeWrapped: String,
        kek: ByteArray,
        vaultKey: ByteArray
    ) {
        runCatching {
            val keystoreWrapped = keystoreWrap(codeWrapped, KEYSTORE_TEE_ALIAS) ?: return
            val roundTrip = keystoreUnwrap(keystoreWrapped, KEYSTORE_TEE_ALIAS) ?: return
            val unwrapped = unwrapKey(kek, roundTrip) ?: return
            val verified = MessageDigest.isEqual(unwrapped, vaultKey)
            unwrapped.fill(0)
            if (!verified) return
            val saved = prefs(context).edit()
                .putString(PREF_KEYSTORE_WRAPPED_KEY, keystoreWrapped)
                .putString(PREF_KEYSTORE_ALIAS, KEYSTORE_TEE_ALIAS)
                .remove(PREF_WRAPPED_KEY)
                .commit()
            if (saved) deleteKeystoreKey(KEYSTORE_ALIAS)
        }
    }

    @Synchronized
    fun createCode(context: Context, code: String): Boolean {
        if (hasCode(context) || code.length !in 4..6 || !code.all { it.isDigit() }) return false
        return runCatching {
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val vaultKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val kek = deriveKek(code, salt, ITERATIONS)
            try {
                val wrapped = wrapKey(kek, vaultKey)
                val keystoreWrapped = keystoreWrap(wrapped, KEYSTORE_TEE_ALIAS)
                    ?.takeIf { keystoreUnwrap(it, KEYSTORE_TEE_ALIAS) == wrapped }
                val editor = prefs(context).edit()
                    .putString(PREF_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putInt(PREF_ITERATIONS, ITERATIONS)
                if (keystoreWrapped != null) {
                    editor.putString(PREF_KEYSTORE_WRAPPED_KEY, keystoreWrapped)
                        .putString(PREF_KEYSTORE_ALIAS, KEYSTORE_TEE_ALIAS)
                        .remove(PREF_WRAPPED_KEY)
                } else {
                    editor.putString(PREF_WRAPPED_KEY, wrapped)
                        .remove(PREF_KEYSTORE_WRAPPED_KEY)
                        .remove(PREF_KEYSTORE_ALIAS)
                }
                val saved = editor
                    .putBoolean("mola_code_encrypt", true)
                    .putBoolean("mola_code_auto_lock_enabled", false)
                    .putInt("mola_code_auto_lock_seconds", 0)
                    .commit()
                if (saved) {
                    MolaCodeSession.unlock(vaultKey)
                    mutableCodeGeneration.value++
                }
                saved
            } finally {
                kek.fill(0)
                vaultKey.fill(0)
            }
        }.getOrDefault(false)
    }

    @Synchronized
    fun verifyCode(context: Context, code: String): Boolean {
        if (!hasCode(context)) return false
        return runCatching {
            val prefs = prefs(context)
            val salt = Base64.decode(prefs.getString(PREF_SALT, null), Base64.NO_WRAP)
            val keystoreWrapped = prefs.getString(PREF_KEYSTORE_WRAPPED_KEY, null)
            val legacyWrapped = prefs.getString(PREF_WRAPPED_KEY, null)
            val keystoreAlias = prefs.getString(PREF_KEYSTORE_ALIAS, null) ?: KEYSTORE_ALIAS
            val iterations = prefs.getInt(PREF_ITERATIONS, ITERATIONS)
            var derivedKek: ByteArray? = null
            val deriveThread = Thread {
                derivedKek = runCatching { deriveKek(code, salt, iterations) }.getOrNull()
            }.apply { start() }
            val wrapped = when {
                keystoreWrapped != null -> keystoreUnwrap(keystoreWrapped, keystoreAlias)
                legacyWrapped != null -> legacyWrapped
                else -> null
            }
            deriveThread.join()
            val kek = derivedKek ?: return false
            try {
                if (wrapped == null) return false
                val vaultKey = unwrapKey(kek, wrapped) ?: return false
                try {
                    if (vaultKey.size != 32) return false
                    if (keystoreWrapped == null || keystoreAlias != KEYSTORE_TEE_ALIAS) {
                        migrateToKeystore(context, wrapped, kek, vaultKey)
                    } else if (legacyWrapped != null) {
                        runCatching {
                            prefs.edit().remove(PREF_WRAPPED_KEY).commit()
                        }
                    }
                    MolaCodeSession.unlock(vaultKey)
                    true
                } finally {
                    vaultKey.fill(0)
                }
            } finally {
                kek.fill(0)
            }
        }.getOrDefault(false)
    }

    @Synchronized
    fun removeCode(context: Context, code: String): Boolean {
        if (!verifyCode(context, code)) return false
        if (!MolaVault.decryptAllToNormal(context)) return false
        if (MolaVault.hasPreservedOrphans(context)) return false
        val removed = prefs(context).edit()
            .remove(PREF_SALT)
            .remove(PREF_WRAPPED_KEY)
            .remove(PREF_KEYSTORE_WRAPPED_KEY)
            .remove(PREF_KEYSTORE_ALIAS)
            .remove(PREF_ITERATIONS)
            .putBoolean("mola_code_app", false)
            .putBoolean("mola_code_hidden", false)
            .putBoolean("mola_code_trash", false)
            .putBoolean("mola_code_encrypt", false)
            .putBoolean("mola_code_auto_lock_enabled", false)
            .putInt("mola_code_auto_lock_seconds", 0)
            .putBoolean("mola_intruder_photo", false)
            .putInt("mola_intruder_wrong_count", 0)
            .commit()
        if (removed) {
            deleteAllKeystoreKeys()
            mutableCodeGeneration.value++
            MolaVault.clearDecryptedCache(context)
            MolaCodeSession.lock()
        }
        return removed
    }

    @Synchronized
    fun changeCode(context: Context, currentCode: String, newCode: String): Boolean {
        if (newCode.length !in 4..6 || !newCode.all { it.isDigit() }) return false
        if (!verifyCode(context, currentCode)) return false
        val vaultKey = MolaCodeSession.vaultKey?.copyOf() ?: return false
        return try {
            val hadKeystoreWrap = prefs(context).contains(PREF_KEYSTORE_WRAPPED_KEY)
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val kek = deriveKek(newCode, salt, ITERATIONS)
            try {
                val wrapped = wrapKey(kek, vaultKey)
                val keystoreWrapped = keystoreWrap(wrapped, KEYSTORE_TEE_ALIAS)
                    ?.takeIf { keystoreUnwrap(it, KEYSTORE_TEE_ALIAS) == wrapped }
                if (hadKeystoreWrap && keystoreWrapped == null) {
                    false
                } else {
                    val editor = prefs(context).edit()
                        .putString(PREF_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                        .putInt(PREF_ITERATIONS, ITERATIONS)
                    if (keystoreWrapped != null) {
                        editor.putString(PREF_KEYSTORE_WRAPPED_KEY, keystoreWrapped)
                            .putString(PREF_KEYSTORE_ALIAS, KEYSTORE_TEE_ALIAS)
                            .remove(PREF_WRAPPED_KEY)
                    } else {
                        editor.putString(PREF_WRAPPED_KEY, wrapped)
                            .remove(PREF_KEYSTORE_WRAPPED_KEY)
                            .remove(PREF_KEYSTORE_ALIAS)
                    }
                    val saved = editor.commit()
                    if (saved && keystoreWrapped != null) deleteKeystoreKey(KEYSTORE_ALIAS)
                    saved
                }
            } finally {
                kek.fill(0)
            }
        } catch (_: Exception) {
            false
        } finally {
            vaultKey.fill(0)
        }
    }
}

data class VaultEntry(
    val id: String,
    val kind: String,
    val name: String,
    val album: String,
    val relativePath: String,
    val mimeType: String,
    val video: Boolean,
    val timestampSeconds: Long,
    val dateTakenMillis: Long,
    val modifiedSeconds: Long,
    val widthPx: Int,
    val heightPx: Int,
    val durationMs: Long,
    val sizeBytes: Long,
    val sha256: String,
    val pending: Boolean,
    val restoredUri: String = ""
)

object MolaVault {
    private const val CHUNK_SIZE = 1024 * 1024
    private val magic = "MOLAVLT1".toByteArray(Charsets.UTF_8)

    @Volatile
    var lastDecryptFailureStage: String? = null
        private set

    private fun failDecrypt(stage: String): Boolean {
        lastDecryptFailureStage = stage
        return false
    }

    fun vaultDir(context: Context): File =
        File(context.filesDir, "mola_vault").apply { mkdirs() }

    fun cacheDir(context: Context): File =
        File(context.cacheDir, "mola_code_cache").apply { mkdirs() }

    fun hasEncryptedEntries(context: Context): Boolean =
        vaultDir(context).listFiles()?.any { it.name.endsWith(".molaenc") } == true

    private fun orphanDir(context: Context): File =
        File(context.filesDir, "mola_vault_orphans").apply { mkdirs() }

    fun hasPreservedOrphans(context: Context): Boolean =
        hasEncryptedEntries(context) ||
            orphanDir(context).listFiles()?.any { it.name.endsWith(".molaenc") } == true

    private fun fileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun quarantineOrphans(context: Context) {
        val orphans = vaultDir(context).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".molaenc") }
            .orEmpty()
        if (orphans.isEmpty()) return
        var preserved = orphanDir(context).listFiles()
            ?.count { it.isFile && it.name.endsWith(".molaenc") } ?: 0
        for (orphan in orphans) {
            var target = File(orphanDir(context), orphan.name)
            var suffix = 1
            while (target.exists() &&
                (target.length() != orphan.length() ||
                    runCatching { fileSha256(target) != fileSha256(orphan) }
                        .getOrDefault(true))
            ) {
                target = File(
                    orphanDir(context),
                    orphan.name.removeSuffix(".molaenc") + "-" + suffix + ".molaenc"
                )
                suffix++
            }
            val moved = runCatching {
                if (target.exists()) {
                    orphan.delete()
                } else if (orphan.renameTo(target)) {
                    true
                } else {
                    val length = orphan.length()
                    val sha256 = fileSha256(orphan)
                    orphan.inputStream().use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                    check(target.length() == length)
                    check(fileSha256(target) == sha256)
                    orphan.delete()
                }
            }.getOrDefault(false)
            if (moved) preserved++
        }
        runCatching {
            context.getSharedPreferences("mola", Context.MODE_PRIVATE).edit()
                .putInt("mola_vault_orphan_count", preserved)
                .commit()
        }
    }

    private fun indexFile(context: Context) = File(vaultDir(context), "index.enc")
    private fun entryFile(context: Context, id: String) = File(vaultDir(context), "$id.molaenc")
    private fun pendingFile(context: Context, id: String) = File(vaultDir(context), "$id.pending")

    private fun encryptIndex(context: Context, entries: List<VaultEntry>) {
        val key = MolaCodeSession.vaultKey ?: error("locked")
        val array = JSONArray()
        for (entry in entries) {
            array.put(JSONObject().apply {
                put("id", entry.id)
                put("kind", entry.kind)
                put("name", entry.name)
                put("album", entry.album)
                put("relativePath", entry.relativePath)
                put("mimeType", entry.mimeType)
                put("video", entry.video)
                put("timestampSeconds", entry.timestampSeconds)
                put("dateTakenMillis", entry.dateTakenMillis)
                put("modifiedSeconds", entry.modifiedSeconds)
                put("widthPx", entry.widthPx)
                put("heightPx", entry.heightPx)
                put("durationMs", entry.durationMs)
                put("sizeBytes", entry.sizeBytes)
                put("sha256", entry.sha256)
                put("pending", entry.pending)
                put("restoredUri", entry.restoredUri)
            })
        }
        val plain = array.toString().toByteArray(Charsets.UTF_8)
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD("MolaVaultIndexV1".toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(plain)
        val temp = File(vaultDir(context), "index.tmp")
        temp.outputStream().use { output ->
            output.write(magic)
            output.write(iv)
            output.write(encrypted)
        }
        val target = indexFile(context)
        if (target.exists()) target.delete()
        check(temp.renameTo(target))
    }

    fun loadEntries(context: Context): List<VaultEntry> =
        loadEntriesStrict(context).orEmpty()

    private fun loadEntriesStrict(context: Context): List<VaultEntry>? {
        val key = MolaCodeSession.vaultKey ?: return null
        val file = indexFile(context)
        if (!file.isFile) return emptyList()
        return runCatching {
            val bytes = file.readBytes()
            check(bytes.size > magic.size + 12 + 16)
            check(bytes.copyOfRange(0, magic.size).contentEquals(magic))
            val iv = bytes.copyOfRange(magic.size, magic.size + 12)
            val encrypted = bytes.copyOfRange(magic.size + 12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD("MolaVaultIndexV1".toByteArray(Charsets.UTF_8))
            val array = JSONArray(String(cipher.doFinal(encrypted), Charsets.UTF_8))
            val entries = mutableListOf<VaultEntry>()
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                entries += VaultEntry(
                    id = item.getString("id"),
                    kind = item.getString("kind"),
                    name = item.getString("name"),
                    album = item.optString("album"),
                    relativePath = item.optString("relativePath"),
                    mimeType = item.optString("mimeType"),
                    video = item.optBoolean("video"),
                    timestampSeconds = item.optLong("timestampSeconds"),
                    dateTakenMillis = item.optLong("dateTakenMillis"),
                    modifiedSeconds = item.optLong("modifiedSeconds"),
                    widthPx = item.optInt("widthPx"),
                    heightPx = item.optInt("heightPx"),
                    durationMs = item.optLong("durationMs"),
                    sizeBytes = item.optLong("sizeBytes"),
                    sha256 = item.optString("sha256"),
                    pending = item.optBoolean("pending"),
                    restoredUri = item.optString("restoredUri")
                )
            }
            entries
        }.getOrNull()
    }

    private fun saveEntries(context: Context, entries: List<VaultEntry>) {
        encryptIndex(context, entries)
    }

    private fun nonce(baseNonce: ByteArray, chunkIndex: Int): ByteArray {
        val nonce = baseNonce.copyOf()
        val value = ByteBuffer.wrap(nonce, 8, 4).int xor chunkIndex
        ByteBuffer.wrap(nonce, 8, 4).putInt(value)
        return nonce
    }

    private fun aad(header: ByteArray, chunkIndex: Int, finalChunk: Boolean): ByteArray =
        header + ByteBuffer.allocate(5).putInt(chunkIndex).put(if (finalChunk) 1 else 0).array()

    private fun encryptStream(input: InputStream, output: OutputStream): Pair<String, Long> {
        val key = MolaCodeSession.vaultKey ?: error("locked")
        val baseNonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val header = ByteBuffer.allocate(magic.size + 1 + 4 + 12)
            .put(magic)
            .put(1)
            .putInt(CHUNK_SIZE)
            .put(baseNonce)
            .array()
        val dataOutput = DataOutputStream(output)
        dataOutput.write(header)
        val digest = MessageDigest.getInstance("SHA-256")
        var plainLength = 0L
        var chunkIndex = 0
        var current = ByteArray(CHUNK_SIZE)
        var currentLength = readChunk(input, current)
        if (currentLength == 0) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(128, nonce(baseNonce, 0))
            )
            cipher.updateAAD(aad(header, 0, true))
            val encrypted = cipher.doFinal(ByteArray(0))
            dataOutput.writeInt(encrypted.size)
            dataOutput.write(encrypted)
            dataOutput.flush()
            return digest.digest().joinToString("") { "%02x".format(it) } to 0L
        }
        while (currentLength > 0) {
            val next = ByteArray(CHUNK_SIZE)
            val nextLength = readChunk(input, next)
            val finalChunk = nextLength == 0
            digest.update(current, 0, currentLength)
            plainLength += currentLength
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(128, nonce(baseNonce, chunkIndex))
            )
            cipher.updateAAD(aad(header, chunkIndex, finalChunk))
            val encrypted = cipher.doFinal(current, 0, currentLength)
            dataOutput.writeInt(encrypted.size)
            dataOutput.write(encrypted)
            chunkIndex++
            current = next
            currentLength = nextLength
        }
        dataOutput.flush()
        return digest.digest().joinToString("") { "%02x".format(it) } to plainLength
    }

    private fun readChunk(input: InputStream, buffer: ByteArray): Int {
        var read = 0
        while (read < buffer.size) {
            val count = input.read(buffer, read, buffer.size - read)
            if (count < 0) break
            if (count == 0) {
                val single = input.read()
                if (single < 0) break
                buffer[read++] = single.toByte()
            } else {
                read += count
            }
        }
        return read
    }

    private fun decryptStream(input: InputStream, output: OutputStream): String {
        val key = MolaCodeSession.vaultKey ?: error("locked")
        val data = DataInputStream(input)
        val header = ByteArray(magic.size + 1 + 4 + 12)
        data.readFully(header)
        check(header.copyOfRange(0, magic.size).contentEquals(magic))
        check(header[magic.size].toInt() == 1)
        val headerBuffer = ByteBuffer.wrap(header)
        headerBuffer.position(magic.size + 1)
        val chunkSize = headerBuffer.int
        val baseNonce = ByteArray(12).also { headerBuffer.get(it) }
        check(chunkSize in 1024..(8 * 1024 * 1024))
        val digest = MessageDigest.getInstance("SHA-256")
        var chunkIndex = 0
        while (true) {
            val encryptedLength = try {
                data.readInt()
            } catch (_: Exception) {
                error("truncated vault file")
            }
            check(encryptedLength in 16..(chunkSize + 16))
            val encrypted = ByteArray(encryptedLength)
            data.readFully(encrypted)
            val nextLength = try {
                data.readInt()
            } catch (_: Exception) {
                -1
            }
            val finalChunk = nextLength < 0
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(128, nonce(baseNonce, chunkIndex))
            )
            cipher.updateAAD(aad(header, chunkIndex, finalChunk))
            val plain = cipher.doFinal(encrypted)
            digest.update(plain)
            output.write(plain)
            chunkIndex++
            if (finalChunk) break
            var pendingLength = nextLength
            while (true) {
                check(pendingLength in 16..(chunkSize + 16))
                val nextEncrypted = ByteArray(pendingLength)
                data.readFully(nextEncrypted)
                val followingLength = try {
                    data.readInt()
                } catch (_: Exception) {
                    -1
                }
                val nextFinal = followingLength < 0
                val nextCipher = Cipher.getInstance("AES/GCM/NoPadding")
                nextCipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(key, "AES"),
                    GCMParameterSpec(128, nonce(baseNonce, chunkIndex))
                )
                nextCipher.updateAAD(aad(header, chunkIndex, nextFinal))
                val nextPlain = nextCipher.doFinal(nextEncrypted)
                digest.update(nextPlain)
                output.write(nextPlain)
                chunkIndex++
                if (nextFinal) {
                    return digest.digest().joinToString("") { "%02x".format(it) }
                }
                pendingLength = followingLength
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun mediaDetails(context: Context, item: MediaItem): Pair<String, String> {
        var relativePath = ""
        var mimeType = context.contentResolver.getType(item.uri).orEmpty()
        val columns = mutableListOf(MediaStore.MediaColumns.MIME_TYPE)
        if (Build.VERSION.SDK_INT >= 29) columns += MediaStore.MediaColumns.RELATIVE_PATH
        runCatching {
            context.contentResolver.query(item.uri, columns.toTypedArray(), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val mimeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                    if (mimeIndex >= 0) mimeType = cursor.getString(mimeIndex).orEmpty()
                    if (Build.VERSION.SDK_INT >= 29) {
                        val pathIndex = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                        if (pathIndex >= 0) relativePath = cursor.getString(pathIndex).orEmpty()
                    }
                }
            }
        }
        if (mimeType.isBlank()) mimeType = if (item.video) "video/mp4" else "image/jpeg"
        return relativePath to mimeType
    }

    fun encryptItem(context: Context, item: MediaItem, kind: String): Pair<String, Uri?>? {
        if (!MolaCodeSession.unlocked) return null
        val id = UUID.randomUUID().toString()
        val temp = File(vaultDir(context), "$id.tmp")
        val target = entryFile(context, id)
        return runCatching {
            val (sha256, plainLength) = context.contentResolver.openInputStream(item.uri)?.use { input ->
                temp.outputStream().use { output ->
                    encryptStream(input, output)
                }
            } ?: error("cannot read media")
            val verifiedSha = temp.inputStream().use { input ->
                decryptStream(input, object : OutputStream() {
                    override fun write(b: Int) = Unit
                    override fun write(b: ByteArray, off: Int, len: Int) = Unit
                })
            }
            check(MessageDigest.isEqual(
                sha256.toByteArray(Charsets.UTF_8),
                verifiedSha.toByteArray(Charsets.UTF_8)
            ))
            check(plainLength > 0L)
            val existing = loadEntries(context).firstOrNull {
                it.kind == kind && it.sizeBytes == plainLength &&
                    it.sha256 == sha256 && entryFile(context, it.id).isFile
            }
            if (existing != null) {
                temp.delete()
                val owned = Build.VERSION.SDK_INT < 30 ||
                    item.ownerPackage == context.packageName || canManageMedia(context)
                val deleted = owned && runCatching {
                    context.contentResolver.delete(item.uri, null, null) > 0
                }.getOrDefault(false)
                val stillReadable = deleted &&
                    (readableMediaLength(context, item.uri) ?: 0L) > 0L
                return@runCatching if (deleted && !stillReadable) {
                    removeRescuePreferenceUris(context, listOf(item.uri))
                    existing.id to null
                } else {
                    pendingFile(context, existing.id).writeText(item.uri.toString())
                    saveEntries(
                        context,
                        loadEntries(context).map {
                            if (it.id == existing.id) it.copy(pending = true) else it
                        }
                    )
                    existing.id to item.uri
                }
            }
            check(temp.renameTo(target))
            val (relativePath, mimeType) = mediaDetails(context, item)
            val entry = VaultEntry(
                id = id,
                kind = kind,
                name = displayMolaName(item.name),
                album = item.album,
                relativePath = relativePath,
                mimeType = mimeType,
                video = item.video,
                timestampSeconds = item.timestampSeconds,
                dateTakenMillis = item.dateTakenMillis,
                modifiedSeconds = item.modifiedSeconds,
                widthPx = item.widthPx,
                heightPx = item.heightPx,
                durationMs = item.durationMs,
                sizeBytes = plainLength,
                sha256 = sha256,
                pending = true
            )
            saveEntries(context, loadEntries(context) + entry)
            pendingFile(context, id).writeText(item.uri.toString())
            val owned = Build.VERSION.SDK_INT < 30 ||
                item.ownerPackage == context.packageName || canManageMedia(context)
            val deleteReturned = owned && runCatching {
                context.contentResolver.delete(item.uri, null, null) > 0
            }.getOrDefault(false)
            val deleted = deleteReturned &&
                (readableMediaLength(context, item.uri) ?: 0L) <= 0L
            if (deleted) {
                pendingFile(context, id).delete()
                saveEntries(
                    context,
                    loadEntries(context).map {
                        if (it.id == id) it.copy(pending = false) else it
                    }
                )
                id to null
            } else {
                id to item.uri
            }
        }.getOrElse {
            temp.delete()
            target.delete()
            pendingFile(context, id).delete()
            runCatching {
                if (MolaCodeSession.unlocked) {
                    saveEntries(context, loadEntries(context).filterNot { entry -> entry.id == id })
                }
            }
            null
        }
    }

    fun pendingIdsForUris(context: Context, uris: List<Uri>): List<String> {
        val wanted = uris.map { it.toString() }.toSet()
        return vaultDir(context).listFiles()
            ?.filter { it.name.endsWith(".pending") }
            ?.filter { runCatching { it.readText() in wanted }.getOrDefault(false) }
            ?.map { it.name.removeSuffix(".pending") }
            .orEmpty()
    }

    fun hasPendingFor(context: Context, uris: List<Uri>): Boolean =
        pendingIdsForUris(context, uris).isNotEmpty()

    fun activatePending(context: Context, ids: List<String>) {
        for (id in ids) pendingFile(context, id).delete()
        if (MolaCodeSession.unlocked && ids.isNotEmpty()) {
            runCatching {
                saveEntries(
                    context,
                    loadEntries(context).map {
                        if (it.id in ids) it.copy(pending = false) else it
                    }
                )
            }
        }
    }

    fun rollbackPending(context: Context, ids: List<String>) {
        for (id in ids) {
            entryFile(context, id).delete()
            pendingFile(context, id).delete()
            clearCacheFor(context, id)
        }
        if (MolaCodeSession.unlocked && ids.isNotEmpty()) {
            runCatching {
                saveEntries(context, loadEntries(context).filterNot { it.id in ids })
            }
        }
    }

    private fun isEntryActive(context: Context, entry: VaultEntry): Boolean {
        if (!entry.pending) return true
        val pending = pendingFile(context, entry.id)
        if (!pending.isFile) return true
        val original = runCatching { Uri.parse(pending.readText()) }.getOrNull() ?: return true
        val exists = runCatching {
            context.contentResolver.query(
                original,
                arrayOf(MediaStore.MediaColumns._ID),
                null,
                null,
                null
            )?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
        if (!exists) {
            pending.delete()
            return true
        }
        return false
    }

    fun materializeItems(context: Context, kind: String): List<MediaItem> {
        if (!MolaCodeSession.unlocked) return emptyList()
        return loadEntries(context)
            .filter { it.kind == kind && it.sizeBytes > 0L && it.restoredUri.isBlank() && isEntryActive(context, it) }
            .sortedByDescending { it.timestampSeconds }
            .mapNotNull { entry ->
                val cacheFile = materializeEntry(context, entry) ?: return@mapNotNull null
                val uri = FileProvider.getUriForFile(
                    context,
                    context.packageName + ".fileprovider",
                    cacheFile
                )
                MediaItem(
                    uri = uri,
                    name = entry.name,
                    timestampSeconds = entry.timestampSeconds,
                    video = entry.video,
                    durationMs = entry.durationMs,
                    album = entry.album,
                    dateTakenMillis = entry.dateTakenMillis,
                    widthPx = entry.widthPx,
                    heightPx = entry.heightPx,
                    ownerPackage = context.packageName,
                    modifiedSeconds = entry.modifiedSeconds,
                    sizeBytes = entry.sizeBytes,
                    vaultId = entry.id
                )
            }
    }

    private fun cacheFile(context: Context, entry: VaultEntry): File {
        val safeName = entry.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(cacheDir(context), entry.id + "_" + safeName)
    }

    private fun materializeEntry(context: Context, entry: VaultEntry): File? {
        val target = cacheFile(context, entry)
        if (target.isFile && target.length() == entry.sizeBytes) {
            if (entry.video) return target
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(target.absolutePath, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) return target
            val imageDecoderReadable = runCatching {
                var width = 0
                var height = 0
                val bitmap = ImageDecoder.decodeBitmap(
                    ImageDecoder.createSource(target)
                ) { decoder, info, _ ->
                    width = info.size.width
                    height = info.size.height
                    decoder.setTargetSize(1, 1)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                bitmap.recycle()
                width > 0 && height > 0
            }.getOrDefault(false)
            if (imageDecoderReadable) return target
            target.delete()
        }
        val temp = File(
            cacheDir(context),
            entry.id + "." + UUID.randomUUID().toString() + ".tmp"
        )
        return runCatching {
            val sha256 = entryFile(context, entry.id).inputStream().use { input ->
                temp.outputStream().use { output -> decryptStream(input, output) }
            }
            check(temp.length() == entry.sizeBytes)
            check(MessageDigest.isEqual(
                sha256.toByteArray(Charsets.UTF_8),
                entry.sha256.toByteArray(Charsets.UTF_8)
            ))
            if (target.exists()) target.delete()
            check(temp.renameTo(target))
            target
        }.getOrElse {
            temp.delete()
            null
        }
    }

    fun decryptAllToNormal(context: Context): Boolean =
        decryptToNormal(context, null)

    fun decryptKindToNormal(context: Context, kind: String): Boolean =
        decryptToNormal(context, kind)

    private fun decryptToNormal(context: Context, kind: String?): Boolean {
        lastDecryptFailureStage = null
        if (!MolaCodeSession.unlocked) return failDecrypt("session locked")
        val indexed = loadEntriesStrict(context)
            ?: return failDecrypt("index unreadable")
        val entries = indexed.filter { kind == null || it.kind == kind }
        var allRestored = true
        for (entry in entries) {
            if (!isEntryActive(context, entry)) {
                val original = runCatching {
                    Uri.parse(pendingFile(context, entry.id).readText())
                }.getOrNull()
                if (original != null && restoredContentProven(context, entry, original)) {
                    if (!saveRescuePreferenceUri(context, entry.kind, original)) {
                        lastDecryptFailureStage = "preference save failed"
                        allRestored = false
                        continue
                    }
                    if (!finishRestoredEntry(context, entry)) {
                        if (lastDecryptFailureStage == null) {
                            lastDecryptFailureStage = "index save failed"
                        }
                        allRestored = false
                    }
                    continue
                }
                if (!entryFile(context, entry.id).isFile) {
                    lastDecryptFailureStage = "vault file missing"
                    allRestored = false
                    continue
                }
            }
            val normalName = if (entry.kind == "hidden") {
                molaHideName(entry.name)
            } else {
                molaTrashName(entry.name)
            }
            if (!restoreEntryAs(context, entry.id, normalName, true)) {
                allRestored = false
            }
        }
        if (!allRestored) {
            if (lastDecryptFailureStage == null) {
                lastDecryptFailureStage = "restore failed"
            }
            return false
        }
        val remaining = loadEntriesStrict(context)
            ?: return failDecrypt("index unreadable")
        if (kind == null && remaining.isNotEmpty()) {
            return failDecrypt("encrypted entries remain")
        }
        if (remaining.isEmpty()) {
            entries.forEach { entryFile(context, it.id).delete() }
            quarantineOrphans(context)
            clearDecryptedCache(context)
            if (hasEncryptedEntries(context)) {
                return failDecrypt("orphan file preserved")
            }
            indexFile(context).delete()
        }
        lastDecryptFailureStage = null
        return true
    }

    fun restoreEntry(context: Context, id: String): Boolean {
        val entry = loadEntries(context).firstOrNull { it.id == id } ?: return false
        return restoreEntryAs(context, id, entry.name)
    }

    private fun restoreRelativePath(entry: VaultEntry): String {
        val fallback = if (entry.video) "Movies/Mola Galery" else "Pictures/Mola Galery"
        val path = entry.relativePath.trim().trim('/')
        if (path.isBlank()) return fallback
        val primary = path.substringBefore('/')
        val allowed = if (entry.video) {
            listOf("DCIM", "Movies", "Pictures")
        } else {
            listOf("DCIM", "Pictures")
        }
        return if (allowed.any { it.equals(primary, ignoreCase = true) }) path else fallback
    }

    private fun finishRestoredEntry(context: Context, entry: VaultEntry): Boolean {
        return runCatching {
            saveEntries(context, loadEntries(context).filterNot { it.id == entry.id })
            entryFile(context, entry.id).delete()
            pendingFile(context, entry.id).delete()
            clearCacheFor(context, entry.id)
            true
        }.getOrElse {
            lastDecryptFailureStage = "index save failed"
            false
        }
    }

    private fun restoredContentProven(context: Context, entry: VaultEntry, uri: Uri): Boolean {
        val length = readableMediaLength(context, uri)
        if (length == 0L) return false
        if (length != null && length > 1L &&
            (entry.sizeBytes <= 0 || length == entry.sizeBytes)
        ) {
            return true
        }
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            val buffer = ByteArray(1024 * 1024)
            context.contentResolver.openInputStream(uri)?.use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    digest.update(buffer, 0, count)
                    total += count
                }
            } ?: return@runCatching false
            if (entry.sizeBytes > 0 && total != entry.sizeBytes) return@runCatching false
            if (entry.sha256.isBlank()) return@runCatching total > 0
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            MessageDigest.isEqual(
                sha256.toByteArray(Charsets.UTF_8),
                entry.sha256.toByteArray(Charsets.UTF_8)
            )
        }.getOrDefault(false)
    }

    private fun rescueAnchorExists(context: Context, entry: VaultEntry, uri: Uri): Boolean {
        val prefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        val key = if (entry.kind == "hidden") "hidden" else "mola_trash"
        val canonical = canonicalHiddenUri(uri.toString())
        return prefs.getStringSet(key, emptySet()).orEmpty()
            .any { canonicalHiddenUri(it) == canonical }
    }

    private fun restoredRowProven(context: Context, entry: VaultEntry, uri: Uri): Boolean {
        if (!rescueAnchorExists(context, entry, uri)) return false
        return restoredContentProven(
            context,
            entry,
            canonicalHiddenUri(uri.toString())
        )
    }

    private fun clearRestoredUri(context: Context, id: String): Boolean =
        runCatching {
            saveEntries(
                context,
                loadEntries(context).map {
                    if (it.id == id) it.copy(restoredUri = "") else it
                }
            )
            true
        }.getOrDefault(false)

    private fun restoreEntryAs(
        context: Context,
        id: String,
        displayName: String,
        plainRestore: Boolean = false
    ): Boolean {
        if (!MolaCodeSession.unlocked) return failDecrypt("session locked")
        val entry = loadEntries(context).firstOrNull { it.id == id }
            ?: return failDecrypt("index unreadable")
        if (entry.restoredUri.isNotBlank()) {
            val restoredUri = canonicalHiddenUri(entry.restoredUri)
            if (entry.sizeBytes > 0) {
                val anchored = plainRestore &&
                    rescueAnchorExists(context, entry, restoredUri)
                val restoredLength = readableMediaLength(context, restoredUri)
                val rowKnown = restoredLength != null && restoredLength > 0L &&
                    (anchored || loadMediaItemByUri(context, restoredUri) != null)
                if (rowKnown) {
                    if (plainRestore) {
                        if (!saveRescuePreferenceUri(context, entry.kind, restoredUri)) {
                            return failDecrypt("preference save failed")
                        }
                    } else {
                        removeRescuePreferenceUris(context, listOf(restoredUri))
                    }
                    return finishRestoredEntry(context, entry)
                }
                if (entryFile(context, id).isFile) {
                    runCatching {
                        context.contentResolver.delete(restoredUri, null, null)
                    }
                    removeRescuePreferenceUris(context, listOf(restoredUri))
                    if (!clearRestoredUri(context, id)) {
                        return failDecrypt("index save failed")
                    }
                }
            } else if (restoredContentProven(context, entry, restoredUri)) {
                if (plainRestore) {
                    if (!saveRescuePreferenceUri(context, entry.kind, restoredUri)) {
                        return failDecrypt("preference save failed")
                    }
                } else {
                    removeRescuePreferenceUris(context, listOf(restoredUri))
                }
                return finishRestoredEntry(context, entry)
            } else {
                val length = readableMediaLength(context, restoredUri)
                when {
                    length == 0L -> {
                        runCatching {
                            context.contentResolver.delete(restoredUri, null, null)
                        }
                        removeRescuePreferenceUris(context, listOf(restoredUri))
                        if (!clearRestoredUri(context, id)) {
                            return failDecrypt("index save failed")
                        }
                    }
                    length != null && length > 0L -> {
                        return failDecrypt("hash mismatch")
                    }
                    else -> {
                        if (entryFile(context, id).isFile) {
                            runCatching {
                                context.contentResolver.delete(restoredUri, null, null)
                            }
                        }
                        removeRescuePreferenceUris(context, listOf(restoredUri))
                        if (!clearRestoredUri(context, id)) {
                            return failDecrypt("index save failed")
                        }
                    }
                }
            }
        }
        if (plainRestore) {
            val plainMatch = rescuePlainItems(context, entry.kind)
                .filter {
                    it.sizeBytes == entry.sizeBytes &&
                        displayMolaName(it.name).equals(entry.name, ignoreCase = true)
                }
                .firstOrNull { restoredContentProven(context, entry, it.uri) }
            if (plainMatch != null) {
                if (!saveRescuePreferenceUri(context, entry.kind, plainMatch.uri)) {
                    return failDecrypt("preference save failed")
                }
                return finishRestoredEntry(context, entry)
            }
        }
        if (!entryFile(context, id).isFile) {
            val plainMatch = rescuePlainItems(context, entry.kind)
                .firstOrNull { restoredContentProven(context, entry, it.uri) }
                ?: return failDecrypt("vault file missing")
            if (plainRestore &&
                !saveRescuePreferenceUri(context, entry.kind, plainMatch.uri)
            ) {
                return failDecrypt("preference save failed")
            }
            if (!plainRestore) {
                removeRescuePreferenceUris(context, listOf(plainMatch.uri))
            }
            return finishRestoredEntry(context, entry)
        }
        val fallbackPath = if (entry.video) "Movies/Mola Galery" else "Pictures/Mola Galery"
        val names = if (plainRestore) {
            listOf(displayMolaName(displayName), displayName).distinct()
        } else {
            listOf(displayName)
        }
        var stage = "restore insert failed"
        for (name in names) {
            val attempts = listOf(
                restoreRelativePath(entry) to true,
                fallbackPath to true,
                fallbackPath to false
            ).distinct()
            for ((relativePath, includeDate) in attempts) {
                var newUri: Uri? = null
                val restored = runCatching {
                    val collection = if (entry.video) {
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    } else {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, entry.mimeType)
                        if (entry.widthPx > 0) {
                            put(MediaStore.MediaColumns.WIDTH, entry.widthPx)
                        }
                        if (entry.heightPx > 0) {
                            put(MediaStore.MediaColumns.HEIGHT, entry.heightPx)
                        }
                        if (includeDate && entry.dateTakenMillis > 0) {
                            put(MediaStore.MediaColumns.DATE_TAKEN, entry.dateTakenMillis)
                        }
                        if (entry.sizeBytes > 0) {
                            put(MediaStore.MediaColumns.SIZE, entry.sizeBytes)
                        }
                        if (Build.VERSION.SDK_INT >= 29) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val uri = context.contentResolver.insert(collection, values)
                    if (uri == null) {
                        stage = "restore insert failed"
                        return@runCatching false
                    }
                    newUri = uri
                    val sha256 = try {
                        entryFile(context, id).inputStream().use { input ->
                            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                                decryptStream(input, output)
                            }
                        }
                    } catch (error: Exception) {
                        stage = "vault file unreadable"
                        throw error
                    }
                    if (sha256 == null) {
                        stage = "restore write failed"
                        return@runCatching false
                    }
                    if (entry.sha256.isNotBlank() &&
                        !MessageDigest.isEqual(
                            sha256.toByteArray(Charsets.UTF_8),
                            entry.sha256.toByteArray(Charsets.UTF_8)
                        )
                    ) {
                        stage = "hash mismatch"
                        return@runCatching false
                    }
                    if (Build.VERSION.SDK_INT >= 29) {
                        val done = ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }
                        if (context.contentResolver.update(uri, done, null, null) <= 0) {
                            stage = "restore publish failed"
                            return@runCatching false
                        }
                    }
                    val restoredLength = readableMediaLength(context, uri)
                    if (restoredLength == null || restoredLength <= 0L) {
                        stage = "restore write failed"
                        return@runCatching false
                    }
                    if (plainRestore && name == displayMolaName(displayName) &&
                        entry.kind == "trash" && Build.VERSION.SDK_INT >= 30
                    ) {
                        runCatching {
                            val trashed = ContentValues().apply {
                                put(MediaStore.MediaColumns.IS_TRASHED, 1)
                            }
                            context.contentResolver.update(uri, trashed, null, null)
                        }
                    }
                    if (plainRestore &&
                        !saveRescuePreferenceUri(context, entry.kind, uri)
                    ) {
                        stage = "preference save failed"
                        saveEntries(
                            context,
                            loadEntries(context).map {
                                if (it.id == id) it.copy(restoredUri = uri.toString()) else it
                            }
                        )
                        return@runCatching false
                    }
                    if (!plainRestore) {
                        removeRescuePreferenceUris(context, listOf(uri))
                    }
                    val finished = finishRestoredEntry(context, entry)
                    if (!finished) {
                        stage = "index save failed"
                        runCatching {
                            saveEntries(
                                context,
                                loadEntries(context).map {
                                    if (it.id == id) {
                                        it.copy(restoredUri = uri.toString())
                                    } else it
                                }
                            )
                        }
                    }
                    finished
                }.getOrElse {
                    if (stage == "restore insert failed") stage = "restore write failed"
                    false
                }
                if (restored) return true
                val created = newUri
                if (created != null &&
                    stage !in listOf(
                        "preference save failed",
                        "index save failed"
                    )
                ) {
                    val removed = runCatching {
                        context.contentResolver.delete(created, null, null) > 0
                    }.getOrDefault(false)
                    if (!removed && readableMediaLength(context, created) == 0L) {
                        runCatching {
                            saveEntries(
                                context,
                                loadEntries(context).map {
                                    if (it.id == id) {
                                        it.copy(restoredUri = created.toString())
                                    } else it
                                }
                            )
                        }
                        return failDecrypt(stage)
                    }
                }
                if (stage in listOf(
                        "hash mismatch",
                        "vault file unreadable",
                        "preference save failed",
                        "index save failed"
                    )
                ) {
                    return failDecrypt(stage)
                }
            }
        }
        return failDecrypt(stage)
    }

    private fun suffixedRestoreName(name: String, suffix: Int): String {
        if (suffix <= 0) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        return base + " (" + suffix + ")" + extension
    }

    private fun restoreNameTaken(
        context: Context,
        collection: Uri,
        ownUri: Uri,
        name: String
    ): Boolean {
        val cursor = runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                val queryArgs = android.os.Bundle().apply {
                    putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                    putString(
                        android.content.ContentResolver.QUERY_ARG_SQL_SELECTION,
                        MediaStore.MediaColumns.DISPLAY_NAME + " = ?"
                    )
                    putStringArray(
                        android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                        arrayOf(name)
                    )
                }
                context.contentResolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID),
                    queryArgs,
                    null
                )
            } else {
                context.contentResolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID),
                    MediaStore.MediaColumns.DISPLAY_NAME + " = ?",
                    arrayOf(name),
                    null
                )
            }
        }.getOrNull() ?: return false
        return cursor.use {
            var taken = false
            while (it.moveToNext()) {
                if (it.getLong(0).toString() != ownUri.lastPathSegment) taken = true
            }
            taken
        }
    }

    private fun storedRestoreValue(context: Context, uri: Uri, column: String): String {
        val direct = runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                val queryArgs = android.os.Bundle().apply {
                    putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                    putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                }
                context.contentResolver.query(uri, arrayOf(column), queryArgs, null)
            } else {
                context.contentResolver.query(uri, arrayOf(column), null, null, null)
            }?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
        return direct
    }

    private fun saveHiddenRestoreUri(context: Context, uri: Uri): Boolean =
        saveRescuePreferenceUri(context, "hidden", uri)

    private fun prepareRestoredPlain(
        context: Context,
        collection: Uri,
        uri: Uri,
        displayName: String,
        entry: VaultEntry
    ): Boolean {
        val hidden = isMolaHideName(displayName)
        var suffix = 0
        while (suffix <= 30 &&
            restoreNameTaken(context, collection, uri, suffixedRestoreName(displayName, suffix))
        ) {
            suffix++
        }
        while (suffix <= 30) {
            val candidate = suffixedRestoreName(displayName, suffix)
            suffix++
            if (restoreNameTaken(context, collection, uri, candidate)) continue
            val renamed = runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, candidate)
                }
                context.contentResolver.update(uri, values, null, null) > 0
            }.getOrDefault(false)
            if (!renamed) continue
            val storedName = storedRestoreValue(
                context,
                uri,
                MediaStore.MediaColumns.DISPLAY_NAME
            )
            val prefixed = if (hidden) {
                isMolaHideName(storedName)
            } else {
                isMolaTrashName(storedName)
            }
            val oppositePrefix = if (hidden) {
                isMolaTrashName(storedName)
            } else {
                isMolaHideName(storedName)
            }
            if (prefixed || storedName.isBlank() || !oppositePrefix) {
                val anchored = saveRescuePreferenceUri(context, entry.kind, uri)
                return anchored && restoredRowProven(context, entry, uri)
            }
        }
        if (hidden) {
            return saveHiddenRestoreUri(context, uri) &&
                restoredRowProven(context, entry, uri)
        }
        if (Build.VERSION.SDK_INT < 30) return false
        val trashed = runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_TRASHED, 1)
            }
            context.contentResolver.update(uri, values, null, null) > 0
        }.getOrDefault(false)
        if (!trashed) return false
        return saveRescuePreferenceUri(context, entry.kind, uri) &&
            restoredRowProven(context, entry, uri)
    }

    fun deleteEntry(context: Context, id: String): Boolean {
        if (!MolaCodeSession.unlocked) return false
        return runCatching {
            entryFile(context, id).delete()
            pendingFile(context, id).delete()
            clearCacheFor(context, id)
            saveEntries(context, loadEntries(context).filterNot { it.id == id })
            true
        }.getOrDefault(false)
    }

    private fun clearCacheFor(context: Context, id: String) {
        cacheDir(context).listFiles()
            ?.filter { it.name.startsWith(id + "_") || it.name == id + ".tmp" }
            ?.forEach { it.delete() }
    }

    fun clearDecryptedCache(context: Context) {
        cacheDir(context).listFiles()?.forEach { it.delete() }
    }
}
