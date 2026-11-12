package com.red.music
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE,shadows=[ReplacingAtomicFileShadow::class])
class FreshLoginRecoveryTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private fun newKey()=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private var deviceKey:SecretKey?=newKey()
    private val keys:(Boolean)->SecretKey={create->deviceKey?:if(create)newKey().also{deviceKey=it}else throw SecretReadFailure(SecretFailureKind.MISSING_KEY)}
    private fun archived(bytes:ByteArray)=File(context.noBackupFilesDir,"account-recovery").listFiles().orEmpty().any{it.readBytes().contentEquals(bytes)}

    private val secrets=SecureStore(context,keyProvider=keys)
    private val file get()=File(context.applicationInfo.dataDir,"shared_prefs/redmusic_compose_secrets.xml")
    private fun account(id:Long)=Session(json("userId" to id,"nickname" to "synthetic","cookies" to json("MUSIC_U" to "synthetic-$id")))
    private fun app()=MusicStore(context,secretsOverride=secrets).also{it.initialization.cancel()}
    @Test fun explicitLoginArchivesUnreadableAccountAndSavesNewOne()=runBlocking {
        secrets.write("session",account(1).raw.toString());val old=file.readBytes();deviceKey=null
        val app=app()
        try{
            app.commitLogin(account(2),app.beginLogin())
            assertEquals(2L,app.session!!.id);assertTrue(archived(old))
            assertEquals(2L,Session(org.json.JSONObject(secrets.read("session")!!)).id)
        }finally{app.scope.cancel()}
    }
    @Test fun staleLoginAndArchiveFailureLeaveOriginalUntouched()=runBlocking {
        secrets.write("session",account(1).raw.toString());val old=file.readBytes();deviceKey=null
        val app=app()
        try{
            val stale=app.beginLogin();val current=app.beginLogin();app.commitLogin(account(2),stale)
            assertArrayEquals(old,file.readBytes());assertNull(deviceKey)
            File(context.noBackupFilesDir,"account-recovery").writeText("synthetic obstruction")
            try{app.commitLogin(account(2),current);fail()}catch(_:IllegalStateException){}
            assertArrayEquals(old,file.readBytes());assertNull(deviceKey);assertNull(app.session)
        }finally{app.scope.cancel()}
    }
}
