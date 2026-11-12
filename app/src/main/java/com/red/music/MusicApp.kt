package com.red.music

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import androidx.compose.runtime.*
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import org.json.JSONObject

class MusicApp : Application() {
    lateinit var store: MusicStore

    override fun onCreate() {
        super.onCreate()
        store = MusicStore(this)
    }
}

interface Secrets {
    fun read(name: String): String?

    fun write(name: String, value: String?)
}

class SecureStore(private val context: Context, private val keyProvider: ((Boolean)->SecretKey)? = null) : Secrets {
    private val prefs =
        context.getSharedPreferences("redmusic_compose_secrets", Context.MODE_PRIVATE)
    private val alias = "redmusic_compose_aes"

    private fun key(create: Boolean = true): SecretKey {
        keyProvider?.let { return it(create) }
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let{return it}
        if(!create)throw SecretReadFailure(SecretFailureKind.MISSING_KEY)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                .apply {
                    init(
                        KeyGenParameterSpec.Builder(
                                alias,
                                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                            )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .build()
                    )
                }
                .generateKey()
    }

    @Synchronized
    override fun read(name: String): String? = readEncrypted {
        val raw = prefs.getString(name, null) ?: return@readEncrypted null
        val parts = raw.split('.')
        require(parts.size == 2 && Base64.decode(parts[0], Base64.NO_WRAP).size==12 && Base64.decode(parts[1],Base64.NO_WRAP).size in 16..(16*1024*1024))
        val cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(
                    Cipher.DECRYPT_MODE,
                    key(false),
                    GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)),
                )
            }
        String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }

    @Synchronized
    override fun write(name: String, value: String?) {read(name);writeValue(name,value)}
    @Synchronized internal fun writeRestored(name: String,value:String?) {
        try {read(name)}catch(e:SecretReadFailure){if(!e.recoverable)throw e;archiveEncryptedFile(context,File(context.applicationInfo.dataDir,"shared_prefs/redmusic_compose_secrets.xml"))}
        writeValue(name,value)
    }
    @Synchronized internal fun encryptedSnapshot():Map<String,*> = prefs.all.toMap()
    @Synchronized internal fun rollbackEncrypted(expected:Map<String,*>, original:Map<String,*>) {
        val changed=(expected.keys+original.keys).filter{expected[it]!=original[it]}
        check(changed.all{prefs.all[it]==expected[it]}){"账号已改变，保留最新资料"}
        check(prefs.edit().also{edit->changed.forEach{key->val value=original[key];if(value is String)edit.putString(key,value)else edit.remove(key)}}.commit()){"加密资料回滚未完成"}
    }
    private fun writeValue(name: String,value:String?) {
        val previous=prefs.getString(name,null)
        val editor = prefs.edit()
        if (value == null) editor.remove(name)
        else {
            val cipher =
                Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            val encrypted = cipher.doFinal(value.toByteArray())
            editor.putString(
                name,
                Base64.encodeToString(cipher.iv, Base64.NO_WRAP) +
                    "." +
                    Base64.encodeToString(encrypted, Base64.NO_WRAP),
            )
        }
        if (!editor.commit()) {
            check(prefs.edit().putString(name,previous).commit()){"安全存储写入失败且回滚未完成"}
            throw MusicError("安全存储写入失败")
        }
    }
}

class MusicStore(
    val context: Context,
    apiOverride: MusicApi? = null,
    secretsOverride: Secrets? = null,
    downloadHttp: okhttp3.OkHttpClient = publicHttp,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val preferenceFile =
        AtomicFile(File(context.filesDir, "redmusic_compose_preferences.json"))
    var prefs by
        mutableStateOf(
            runCatching {
                    JSONObject(preferenceFile.openRead().bufferedReader().use { it.readText() })
                }
                .getOrDefault(JSONObject())
        )
        private set

    val secure = secretsOverride ?: SecureStore(context)
    val api by lazy {
        apiOverride
            ?: MusicApi(
                prefs.str("deviceId").ifEmpty {
                    UUID.randomUUID().toString().also { set("deviceId", it) }
                }
            )
    }
    var session by mutableStateOf<Session?>(null)
        private set

    var restoreError by mutableStateOf("")
        private set

    private var messageText by mutableStateOf("")
    var messageDuration = 2600L
        private set

    var message: String
        get() = messageText
        set(value) {
            messageDuration = 2600L
            messageText = value
        }

    fun showError(error: Throwable) {
        message = errorText(error)
        messageDuration = 5000L
    }

    var authEpoch = 0
        private set

    private var authJob: Job? = null
    val downloads = Downloads(this, downloadHttp)
    var player: PlaybackService? by mutableStateOf(null)
    private val lyricCache = LinkedHashMap<Long, Deferred<List<Lyric>>>(8, 0.75f, true)

    val initialization: Job

    init {
        if (!bool("flutterPreferencesCopied")) {
            try {
                val legacy = FlutterMigration.preferences(context)
                val next = JSONObject(legacy.toString())
                prefs.keys().forEach { next.put(it, prefs.get(it)) }
                next.put("flutterPreferencesCopied", true)
                replace(next)
            } catch (_: Exception) {
                message = "旧版设置未能自动迁移；旧数据已保留，可导入旧版备份"
            }
        }
        initialization =
            scope.launch {
                val epoch = authEpoch
                try {
                    if (!bool("flutterCredentialsCopied")) {
                        val old =
                            withContext(Dispatchers.IO) {
                                FlutterMigration.secret(context, "redmusic_session") to
                                    FlutterMigration.secret(context, "webdav_password")
                            }
                        if (epoch == authEpoch) {
                            old.first?.let {
                                val candidate = Session(JSONObject(it))
                                if (!candidate.valid) throw MusicError("旧版账号数据无效，已保留原数据")
                                secure.write("session", it)
                            }
                            old.second?.let { secure.write("webdavPassword", it) }
                            set("flutterCredentialsCopied", true)
                        }
                    }
                    val saved =
                        withContext(Dispatchers.IO) { secure.read("session") }
                            ?.let { Session(JSONObject(it)) }
                    if(saved!=null && !saved.valid)throw SecretReadFailure(SecretFailureKind.FORMAT)
                    if (epoch == authEpoch && saved?.valid == true) {
                        session = saved
                        api.session = saved
                        val verified = api.profile(saved.cookies)
                        if (epoch == authEpoch) {
                            secure.write("session", verified.raw.toString())
                            session = verified
                            api.session = verified
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (epoch == authEpoch) {
                        if (e is MusicError && e.code in listOf(301, 302, 401)){beginLogin();session=null;api.session=null}
                        restoreError = errorText(e)
                        message = restoreError
                    }
                }
            }
    }

    var textScalePreview by mutableStateOf<Float?>(null)
    val appTextScale: Float
        get() =
            textScalePreview ?: prefs.optDouble("appTextScale", 1.0).toFloat().coerceIn(.8f, 1.5f)

    fun set(key: String, value: Any?) =
        replace(JSONObject(prefs.toString()).put(key, value ?: JSONObject.NULL))

    fun replace(value: JSONObject) {
        val output = preferenceFile.startWrite()
        try {
            output.write(value.toString().toByteArray())
            preferenceFile.finishWrite(output)
        } catch (e: Exception) {
            preferenceFile.failWrite(output)
            throw e
        }
        prefs = value
    }

    fun bool(key: String, default: Boolean = false) = prefs.optBoolean(key, default)

    fun int(key: String, default: Int = 0) = prefs.optInt(key, default)

    fun string(key: String, default: String = "") = prefs.str(key).ifEmpty { default }

    fun beginLogin(): Int {
        authJob?.cancel()
        authEpoch++
        return authEpoch
    }

    fun cancelLogin(epoch: Int) {
        if (epoch == authEpoch) beginLogin()
    }

    suspend fun commitLogin(candidate: Session, epoch: Int, recoverUnreadable: Boolean = true) {
        if (epoch != authEpoch) return
        if (!candidate.valid) throw MusicError("登录凭据无效")
        // Commit and epoch checks run on Main, so a cancelled login cannot resurrect a session.
        if (recoverUnreadable && secure is SecureStore) secure.writeRestored("session", candidate.raw.toString())
        else secure.write("session", candidate.raw.toString())
        if (epoch != authEpoch) return
        set("flutterCredentialsCopied", true)
        if (session?.id != candidate.id) {
            downloads.cancel()
            player?.stopPlayback()
        }
        session = candidate
        api.session = candidate
        restoreError = ""
        message = "登录成功"
    }

    suspend fun importCookies(raw: String, epoch: Int) {
        commitLogin(api.profile(parseCookies(raw)), epoch)
    }

    suspend fun refreshSession() {
        val value = session ?: throw MusicError("请先登录账号")
        val epoch = authEpoch
        try {
            commitLogin(api.profile(value.cookies), epoch, recoverUnreadable = false)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (epoch == authEpoch) {
                if (e is MusicError && e.code in listOf(301, 302, 401)){beginLogin();session=null;api.session=null}
                restoreError = errorText(e)
            }
            throw e
        }
    }

    fun logout() {
        beginLogin()
        set("flutterCredentialsCopied", true)
        downloads.cancel()
        player?.clear()
        secure.write("session", null)
        session = null
        api.session = null
        restoreError = ""
        lyricCache.values.forEach { it.cancel() }
        lyricCache.clear()
    }

    internal val backupEpoch get()=authEpoch
    internal fun rollbackBackupSession(value:Session?,expectedEpoch:Int) {
        check(authEpoch==expectedEpoch){"账号已改变，保留当前会话"};beginLogin();session=value;api.session=value
    }
    fun restoreSession(value: Session?, expectedEpoch: Int = authEpoch) {
        check(authEpoch==expectedEpoch){"账号已改变，请重新恢复"}
        if(secure is SecureStore)secure.writeRestored("session",value?.raw?.toString())else secure.write("session",value?.raw?.toString())
        beginLogin()
        session = value
        api.session = value
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun cachedLyrics(id: Long): List<Lyric>? =
        lyricCache[id]
            ?.takeIf { it.isCompleted && !it.isCancelled }
            ?.let { runCatching { it.getCompleted() }.getOrNull() }

    fun lyrics(song: Song, retry: Boolean = false): Deferred<List<Lyric>> {
        if (retry) lyricCache.remove(song.id)?.cancel()
        return lyricCache
            .getOrPut(song.id) { scope.async { api.lyrics(song) } }
            .also { while (lyricCache.size > 8) lyricCache.remove(lyricCache.keys.first()) }
    }

    fun launch(block: suspend () -> Unit): Job =
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showError(e)
            }
        }
}
