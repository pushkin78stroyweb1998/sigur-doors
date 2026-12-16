package ru.lst.doors

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Настройки и журнал — в SharedPreferences (без пароля). */
class PrefsSettings(context: Context) : SettingsStorage {
    private val prefs = context.getSharedPreferences("doors", Context.MODE_PRIVATE)

    override fun load(): ServerSettings? {
        val j = prefs.getString("settings", null) ?: return null
        return runCatching {
            val o = JSONObject(j)
            val ids = o.optJSONArray("ids") ?: JSONArray()
            val cams = o.optJSONObject("cameras") ?: JSONObject()
            ServerSettings(
                host = o.optString("host"), port = o.optInt("port", 3312), user = o.optString("user"),
                rememberPassword = o.optBoolean("remember", true),
                controlAllowedIds = (0 until ids.length()).map { ids.getInt(it) },
                cameras = cams.keys().asSequence().mapNotNull { k ->
                    val c = cams.getJSONObject(k)
                    k.toIntOrNull()?.let { it to CameraBinding(c.getString("host"), c.optInt("port", 554), c.optString("channel", "102"), c.optString("user", "admin")) }
                }.toMap(),
                lastSelectedId = if (o.has("selected")) o.getInt("selected") else null,
            )
        }.getOrNull()
    }

    override fun save(s: ServerSettings) {
        val cams = JSONObject()
        s.cameras.forEach { (id, c) ->
            cams.put(id.toString(), JSONObject().put("host", c.host).put("port", c.port).put("channel", c.channel).put("user", c.user))
        }
        val o = JSONObject().put("host", s.host).put("port", s.port).put("user", s.user)
            .put("remember", s.rememberPassword).put("ids", JSONArray(s.controlAllowedIds)).put("cameras", cams)
        s.lastSelectedId?.let { o.put("selected", it) }
        prefs.edit().putString("settings", o.toString()).apply()
    }

    override fun loadLog(): List<LogEntry> {
        val j = prefs.getString("log", null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(j)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                LogEntry(o.getLong("t"), o.getInt("id"), o.getString("name"), o.getString("action"), o.getBoolean("ok"), o.getString("detail"))
            }
        }.getOrDefault(emptyList())
    }

    override fun saveLog(log: List<LogEntry>) {
        val a = JSONArray()
        log.forEach {
            a.put(JSONObject().put("t", it.time).put("id", it.pointId).put("name", it.pointName)
                .put("action", it.action).put("ok", it.ok).put("detail", it.detail))
        }
        prefs.edit().putString("log", a.toString()).apply()
    }
}

/** Пароль оператора — зашифрован ключом Android Keystore (AES-GCM), ключ не покидает устройство. */
class KeystoreSecrets(context: Context) : SecretStorage {
    private val prefs = context.getSharedPreferences("doors.secrets", Context.MODE_PRIVATE)
    private val alias = "doors.sigur.password"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    override fun load(account: String): String? = runCatching {
        val v = prefs.getString(account, null) ?: return null
        val (iv, data) = v.split(':').map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(c.doFinal(data), Charsets.UTF_8)
    }.getOrNull()

    override fun save(account: String, password: String) {
        runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            val v = Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(c.doFinal(password.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            prefs.edit().putString(account, v).apply()
        }
    }

    override fun delete(account: String) {
        prefs.edit().remove(account).apply()
    }
}
