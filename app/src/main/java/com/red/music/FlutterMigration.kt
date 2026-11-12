package com.red.music

import android.content.Context
import android.util.Base64
import java.security.KeyStore
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import org.json.JSONObject

// Read-only compatibility for the exact preferences and cipher shipped in Flutter 1.1.0.
object FlutterMigration {
    fun preferences(context: Context): JSONObject {
        val old = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        val values = JSONObject()
        for ((rawKey, rawValue) in old.all) {
            if (!rawKey.startsWith("flutter.")) continue
            val key = rawKey.removePrefix("flutter.")
            if (
                key !in Backup.keys &&
                    key !in
                        listOf("downloadTree", "downloadTreeLabel", "deviceId", "notificationAsked")
            )
                continue
            val value =
                if (
                    rawValue is String &&
                        rawValue.startsWith("VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu")
                )
                    rawValue
                        .removePrefix("VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu")
                        .toDoubleOrNull()
                else rawValue
            if (value != null) values.put(key, value)
        }
        val portable = JSONObject()
        Backup.keys.forEach { if (values.has(it)) portable.put(it, values.get(it)) }
        Backup.validate(
            json(
                "app" to "redmusic",
                "schema" to 1,
                "backup_mode" to "safe",
                "preferences" to portable,
            )
        )
        // AudioService's repeat values are none=0, one=1, all=2, group=3.
        if (values.optInt("repeat") == 3) values.put("repeat", 2)
        return values
    }

    fun secret(context: Context, name: String): String? {
        val prefs = context.getSharedPreferences("FlutterSecureStorage", Context.MODE_PRIVATE)
        val value =
            prefs.getString("VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIHNlY3VyZSBzdG9yYWdlCg_$name", null)
                ?: return null
        val keys = context.getSharedPreferences("FlutterSecureKeyStorage", Context.MODE_PRIVATE)
        val wrapped =
            keys.getString("AESVGhpcyBpcyB0aGUga2V5IGZvciBhIHNlY3VyZSBzdG9yYWdlIEFFUyBLZXkK", null)
                ?: throw MusicError("旧版安全密钥不可用，请重新登录或导入备份；旧数据已保留")
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val privateKey =
            keyStore.getKey("${context.packageName}.FlutterSecureStoragePluginKeyOAEP", null)
                ?: throw MusicError("旧版登录密钥不可用，请重新登录；旧数据已保留")
        val rsa = Cipher.getInstance("RSA/ECB/OAEPPadding", "AndroidKeyStoreBCWorkaround")
        rsa.init(
            Cipher.UNWRAP_MODE,
            privateKey,
            OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT),
        )
        val aes = rsa.unwrap(Base64.decode(wrapped, Base64.DEFAULT), "AES", Cipher.SECRET_KEY)
        val bytes = Base64.decode(value, Base64.DEFAULT)
        require(bytes.size >= 28)
        val cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            }
        return String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }
}
