package com.shloka.reminder

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class SyncStatus(
    val repo: String? = null,
    val lastSync: Long = 0,
    val error: String? = null,
    val isPublic: Boolean = false,
    val tokenExpires: String? = null,
    val running: Boolean = false,
)

/** Keeps the phone and one GitHub repository in step. */
class Sync private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("github", Context.MODE_PRIVATE)
    private val store = Store.get(context)

    /** What both sides held after the last sync. */
    private val baseFile = AtomicFile(File(context.filesDir, "sync_base.json"))

    private val state = MutableStateFlow(
        SyncStatus(
            repo = prefs.getString("repo", null), lastSync = prefs.getLong("lastSync", 0),
            error = prefs.getString("error", null), isPublic = prefs.getBoolean("isPublic", false),
            tokenExpires = prefs.getString("tokenExpires", null),
        )
    )
    val status: StateFlow<SyncStatus> = state.asStateFlow()

    /** Not a secret; remembered so that signing in again is quick. */
    var clientId: String
        get() = prefs.getString("clientId", null).orEmpty()
        set(value) = prefs.edit { putString("clientId", value) }

    /** Checks the details with GitHub, and keeps them only if they work. Blocking. */
    @Synchronized
    fun connect(repo: String, token: String) {
        GitHub(repo, token).info()
        prefs.edit {
            putString("repo", repo)
            putString("token", TokenVault.encrypt(token))
        }
        setStatus(SyncStatus(repo = repo))
        run()
        keepInStep()
    }

    @Synchronized
    fun disconnect() {
        val rememberedId = clientId
        prefs.edit { clear() }
        clientId = rememberedId
        state.value = SyncStatus()
        WorkManager.getInstance(context).cancelUniqueWork(NOW)
        WorkManager.getInstance(context).cancelUniqueWork(DAILY)
    }

    /** One full sync. Blocking. Returns false if it is worth trying again later. */
    @Synchronized
    fun run(): Boolean {
        val repo = state.value.repo ?: return true
        state.value = state.value.copy(running = true)
        try {
            val token = prefs.getString("token", null)?.let(TokenVault::decrypt)
                ?: throw SyncException("The saved token can't be read any more. Enter it again.")
            val github = GitHub(repo, token)
            val info = github.info()
            // Someone else may save between our read and write; then read again.
            if ((1..3).none { exchange(github, repo) }) {
                throw SyncException("The repository keeps changing. The app will try again later.", temporary = true)
            }
            setStatus(SyncStatus(repo, System.currentTimeMillis(), null, info.isPublic, info.tokenExpires))
            return true
        } catch (e: SyncException) {
            setStatus(state.value.copy(error = e.message, running = false))
            return !e.temporary
        }
    }

    private fun exchange(github: GitHub, repo: String): Boolean {
        val backupFile = github.read(BACKUP)
        val textFile = github.read(READABLE)
        val base = readBase(repo).takeIf { backupFile != null }
        val backup = backupFile?.let { decodeBackup(it.text, "$BACKUP on GitHub") }
        val remote = textFile?.let { Merge.applyMarkdown(it.text, backup ?: AppData(), base) } ?: backup

        if (remote != null) apply(context) { phone ->
            val mergeBase = base
                ?: if (backup != null) Merge.firstSyncBase(Store.starter(context), phone, remote) else AppData()
            Merge.threeWay(mergeBase, phone, remote)
        }

        val merged = store.data.value.forBackup()
        val json = Store.encode(merged, indent = 2) + "\n"
        val text = Markdown.render(merged)
        // The readable file goes first: if the second save fails, the next sync still sees
        // the older backup.json and simply finishes the job.
        if (text != textFile?.text && !github.write(READABLE, text, textFile, "Update shlokas")) return false
        if (json != backupFile?.text && !github.write(BACKUP, json, backupFile, "Update backup")) return false
        writeBase(repo, merged)
        return true
    }

    private fun readBase(repo: String): AppData? = runCatching {
        val json = JSONObject(baseFile.readFully().decodeToString())
        if (json.getString("repo") == repo) Store.decode(json.getString("data")) else null
    }.getOrNull()

    private fun writeBase(repo: String, data: AppData) {
        val json = JSONObject().put("repo", repo).put("data", Store.encode(data))
        val out = baseFile.startWrite()
        out.write(json.toString().encodeToByteArray())
        baseFile.finishWrite(out)
    }

    private fun setStatus(status: SyncStatus) {
        prefs.edit {
            putLong("lastSync", status.lastSync)
            putString("error", status.error)
            putBoolean("isPublic", status.isPublic)
            putString("tokenExpires", status.tokenExpires)
        }
        state.value = status
    }

    /** Syncs in the background as soon as there is a connection. */
    fun request(delaySeconds: Long = 0) {
        if (state.value.repo == null) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(online).setInitialDelay(delaySeconds, TimeUnit.SECONDS).build(),
        )
    }

    /** Also looks once a day, to fetch shlokas that were added on GitHub. */
    fun keepInStep() {
        if (state.value.repo == null) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            DAILY, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS).setConstraints(online).build(),
        )
    }

    companion object {
        const val BACKUP = "backup.json"
        const val READABLE = "shlokas.md"
        private const val NOW = "sync"
        private const val DAILY = "sync-daily"
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        @Volatile private var instance: Sync? = null

        fun get(context: Context): Sync = instance ?: synchronized(this) {
            instance ?: Sync(context.applicationContext).also { instance = it }
        }

        /** Changes the stored data from outside and brings the alarms in line with it. */
        fun apply(context: Context, change: (AppData) -> AppData) {
            val store = Store.get(context)
            val before = store.data.value.reminders
            store.update(change)
            val ids = store.data.value.reminders.map { it.id }.toSet()
            before.filter { it.id !in ids }.forEach { Alarms.cancel(context, it) }
            Alarms.scheduleAll(context)
        }
    }
}

/** What belongs in a backup: which shloka came last is only this phone's business. */
fun AppData.forBackup() = copy(lastShownId = null)

class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result =
        if (Sync.get(applicationContext).run()) Result.success() else Result.retry()
}

/** Encrypts the token with a key that Android keeps in secure hardware where available. */
object TokenVault {
    private const val ALIAS = "github-token"
    private const val IV_BYTES = 12
    internal var key: () -> SecretKey = ::keystoreKey

    private fun keystoreKey(): SecretKey {
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keystore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")

    fun encrypt(token: String): String {
        val cipher = cipher().apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(token.encodeToByteArray()), Base64.NO_WRAP)
    }

    fun decrypt(stored: String): String? = try {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = cipher().apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        }
        cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
