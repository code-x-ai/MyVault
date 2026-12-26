package com.vault.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.*
import javax.crypto.spec.*

data class Field(val label: String, val value: String = "", val secret: Boolean = false)
data class Item(val id: String, val type: String, val title: String, val folder: String, val fields: List<Field>, val fav: Boolean = false)
data class Data(val folders: List<String>, val items: List<Item>)

class Vault(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("v", 0)
    private val file = AtomicFile(File(ctx.filesDir, "vault.bin"))
    private val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private var key: SecretKey? = null

    val isSetUp get() = prefs.contains("pin")
    val hasFinger get() = prefs.contains("bio")

    private fun cipher(mode: Int, k: SecretKey, iv: ByteArray? = null) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        if (iv == null) init(mode, k) else init(mode, k, GCMParameterSpec(128, iv))
    }
    private fun seal(k: SecretKey, b: ByteArray) = cipher(Cipher.ENCRYPT_MODE, k).let { it.iv + it.doFinal(b) }
    private fun open(k: SecretKey, b: ByteArray) = cipher(Cipher.DECRYPT_MODE, k, b.copyOf(12)).doFinal(b, 12, b.size - 12)

    // Keys held in Android Keystore (cannot be exported)
    private fun hwKey(alias: String, bio: Boolean): SecretKey {
        (ks.getKey(alias, null) as SecretKey?)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256)
            .setUserAuthenticationRequired(bio).setInvalidatedByBiometricEnrollment(bio).build()
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").run { init(spec); generateKey() }
    }
    private fun pinKey(pin: String, salt: ByteArray, rounds: Int = 310_000) = SecretKeySpec(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, rounds, 256)).encoded, "AES")

    private fun put(n: String, b: ByteArray) = prefs.edit().putString(n, Base64.encodeToString(b, Base64.NO_WRAP)).apply()
    private fun get(n: String) = Base64.decode(prefs.getString(n, "")!!, Base64.NO_WRAP)

    fun setup(pin: String) {
        val dek = KeyGenerator.getInstance("AES").run { init(256); generateKey() }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        key = dek
        save(Data(listOf("General", "Personal", "Work", "Banking"), emptyList()))
        put("salt", salt)
        put("pin", seal(hwKey("pin", false), seal(pinKey(pin, salt), dek.encoded)))
    }

    fun waitSeconds() = ((prefs.getLong("until", 0) - System.currentTimeMillis()) / 1000).coerceAtLeast(0)

    fun unlock(pin: String): Boolean {
        if (waitSeconds() > 0) return false
        val fails = prefs.getInt("fails", 0) + 1
        val until = if (fails >= 5) System.currentTimeMillis() + 30_000L * (1 shl minOf(fails - 5, 7)) else 0L
        prefs.edit().putInt("fails", fails).putLong("until", until).commit()
        return try {
            key = SecretKeySpec(open(pinKey(pin, get("salt")), open(hwKey("pin", false), get("pin"))), "AES")
            prefs.edit().remove("fails").remove("until").apply()
            true
        } catch (e: AEADBadTagException) { false }
    }

    fun fingerCipher(enable: Boolean): Cipher =
        if (enable) { ks.deleteEntry("bio"); cipher(Cipher.ENCRYPT_MODE, hwKey("bio", true)) }
        else cipher(Cipher.DECRYPT_MODE, hwKey("bio", true), get("bio").copyOf(12))

    fun fingerDone(c: Cipher, enable: Boolean) {
        if (enable) put("bio", c.iv + c.doFinal(key!!.encoded))
        else get("bio").let { key = SecretKeySpec(c.doFinal(it, 12, it.size - 12), "AES") }
    }
    fun disableFinger() { prefs.edit().remove("bio").apply(); ks.deleteEntry("bio") }
    fun lock() { key = null }

    // Reports where this phone really keeps the Keystore key
    fun hardwareLevel(): String = runCatching {
        val k = ks.getKey("pin", null) as SecretKey
        val info = SecretKeyFactory.getInstance(k.algorithm, "AndroidKeyStore")
            .getKeySpec(k, android.security.keystore.KeyInfo::class.java) as android.security.keystore.KeyInfo
        if (android.os.Build.VERSION.SDK_INT >= 31) when (info.securityLevel) {
            KeyProperties.SECURITY_LEVEL_STRONGBOX -> "StrongBox security chip"
            KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "Hardware (TEE)"
            KeyProperties.SECURITY_LEVEL_SOFTWARE -> "Software only"
            else -> "Secure level not specified"
        } else if (info.isInsideSecureHardware) "Hardware-backed" else "Software only"
    }.getOrDefault("Could not check")

    // .kyr file: "KEYORA" + version, 16-byte salt, 12-byte IV, AES-256-GCM data
    private val magic = "KEYORA".toByteArray() + byteArrayOf(1)
    fun exportBackup(d: Data, password: String): ByteArray {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return magic + salt + seal(pinKey(password, salt, 600_000), toJson(d).toByteArray())
    }
    fun readBackup(b: ByteArray, password: String): Data {
        require(b.size > 51 && b.copyOf(7).contentEquals(magic))
        return fromJson(String(open(pinKey(password, b.copyOfRange(7, 23), 600_000), b.copyOfRange(23, b.size))))
    }

    private fun toJson(d: Data): String {
        val items = d.items.map { i ->
            JSONObject().put("id", i.id).put("type", i.type).put("title", i.title).put("folder", i.folder).put("fav", i.fav)
                .put("fields", JSONArray(i.fields.map { JSONObject().put("l", it.label).put("v", it.value).put("s", it.secret) }))
        }
        return JSONObject().put("folders", JSONArray(d.folders)).put("items", JSONArray(items)).toString()
    }

    fun save(d: Data) {
        val bytes = seal(key!!, toJson(d).toByteArray())
        val out = file.startWrite()
        try { out.write(bytes); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); throw e }
    }

    fun load() = fromJson(String(open(key!!, file.readFully())))

    private fun fromJson(text: String): Data {
        val j = JSONObject(text)
        fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
        val f = j.getJSONArray("folders")
        return Data((0 until f.length()).map { f.getString(it) }, j.getJSONArray("items").objects().map { i ->
            Item(i.getString("id"), i.getString("type"), i.getString("title"), i.getString("folder"),
                i.getJSONArray("fields").objects().map { Field(it.getString("l"), it.getString("v"), it.getBoolean("s")) }, i.optBoolean("fav"))
        })
    }
}
