package com.localreel.app.feature.network

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.Immutable
import com.localreel.app.core.util.VaultCrypto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

enum class NetworkProtocol(val scheme: String, val label: String) {
    SMB("smb", "SMB (NAS / PC)"),
    WEBDAV("webdav", "WebDAV (HTTP/S)")
}

@Immutable
data class NetworkServer(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val protocol: NetworkProtocol,
    val host: String,
    val port: Int = 0,
    val share: String = "",
    val basePath: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = ""
)

data class ParsedNetworkPath(
    val protocol: NetworkProtocol,
    val serverId: String,
    val relativePath: String
)

/**
 * Hardware-backed AES-256-GCM encrypted store for SMB & WebDAV server profiles.
 * Keeps credentials out of VideoItem paths, Room DB, and AppPrefs.
 */
class NetworkServerStore(context: Context) {

    private val appCtx = context.applicationContext
    private val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var loaded = false
    private val _servers = MutableStateFlow<List<NetworkServer>>(emptyList())
    val servers: StateFlow<List<NetworkServer>> = _servers.asStateFlow()

    init {
        ioScope.launch { ensureLoaded() }
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            _servers.value = loadServers()
            loaded = true
        }
    }

    fun getById(id: String): NetworkServer? {
        if (!loaded) ensureLoaded()
        return _servers.value.firstOrNull { it.id == id }
    }

    fun getAllSnapshot(): List<NetworkServer> {
        if (!loaded) ensureLoaded()
        return _servers.value
    }

    fun importServers(imported: List<NetworkServer>, includePasswords: Boolean = true): Int {
        if (imported.isEmpty()) return 0
        if (!loaded) ensureLoaded()
        val existing = _servers.value.toMutableList()
        var count = 0
        for (raw in imported) {
            if (raw.host.isBlank()) continue
            val clean = raw.copy(
                name = raw.name.trim().ifBlank { raw.host.trim() },
                host = raw.host.trim().trimEnd('/'),
                share = raw.share.trim().trim('/', '\\'),
                basePath = raw.basePath.trim().trim('/', '\\'),
                username = raw.username.trim(),
                password = if (includePasswords) raw.password else "",
                domain = raw.domain.trim()
            )
            val dupIdx = existing.indexOfFirst {
                it.protocol == clean.protocol &&
                    it.host.equals(clean.host, ignoreCase = true) &&
                    it.share.equals(clean.share, ignoreCase = true) &&
                    it.basePath.equals(clean.basePath, ignoreCase = true)
            }
            if (dupIdx >= 0) {
                val prev = existing[dupIdx]
                existing[dupIdx] = clean.copy(
                    id = prev.id,
                    password = if (includePasswords && clean.password.isNotEmpty()) clean.password else prev.password
                )
            } else {
                existing.add(clean)
            }
            count++
        }
        if (count > 0) {
            val snap = existing.toList()
            _servers.value = snap
            ioScope.launch { persistServers(snap) }
        }
        return count
    }

    fun save(server: NetworkServer) {
        val clean = server.copy(
            name = server.name.trim().ifBlank { server.host.trim() },
            host = server.host.trim().trimEnd('/'),
            share = server.share.trim().trim('/', '\\'),
            basePath = server.basePath.trim().trim('/', '\\'),
            username = server.username.trim(),
            domain = server.domain.trim()
        )
        val next = _servers.value.filterNot { it.id == clean.id } + clean
        _servers.value = next
        ioScope.launch { persistServers(next) }
    }

    fun delete(id: String) {
        val next = _servers.value.filterNot { it.id == id }
        _servers.value = next
        ioScope.launch { persistServers(next) }
    }

    private fun loadServers(): List<NetworkServer> {
        val encB64 = prefs.getString(KEY_DATA, null) ?: return emptyList()
        val ivB64 = prefs.getString(KEY_IV, null) ?: return emptyList()
        val keyVersion = prefs.getInt(KEY_VER, 1)
        return runCatching {
            val key = if (keyVersion >= 2) VaultCrypto.getOrCreateNetworkKey(appCtx) else VaultCrypto.getOrCreateMasterKey(appCtx)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
            val raw = String(cipher.doFinal(Base64.decode(encB64, Base64.NO_WRAP)), Charsets.UTF_8)
            val list = fromJson(raw)
            // Transparently migrate legacy v1 records off the Private Vault key onto the dedicated network key.
            if (keyVersion < 2) persistServers(list)
            list
        }.getOrDefault(emptyList())
    }

    private fun persistServers(list: List<NetworkServer>) {
        runCatching {
            val key = VaultCrypto.getOrCreateNetworkKey(appCtx)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val enc = cipher.doFinal(toJson(list).toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(KEY_DATA, Base64.encodeToString(enc, Base64.NO_WRAP))
                .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .putInt(KEY_VER, 2)
                .apply()
        }
    }

    companion object {
        const val NET_PREFIX = "net://"
        private const val PREFS_NAME = "localreel_net_servers"
        private const val KEY_DATA = "servers_enc_v1"
        private const val KEY_IV = "servers_iv_v1"
        private const val KEY_VER = "servers_key_ver"

        fun isNetworkPath(path: String): Boolean = path.startsWith(NET_PREFIX)

        fun encodePath(server: NetworkServer, relativePath: String): String {
            val cleanRel = relativePath.replace('\\', '/').trimStart('/')
            val encoded = cleanRel.split('/').filter { it.isNotEmpty() }
                .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
            return "$NET_PREFIX${server.protocol.scheme}/${server.id}/$encoded"
        }

        fun parsePath(path: String): ParsedNetworkPath? {
            if (!path.startsWith(NET_PREFIX)) return null
            val rest = path.removePrefix(NET_PREFIX)
            val s1 = rest.indexOf('/'); if (s1 <= 0) return null
            val proto = NetworkProtocol.entries.firstOrNull { it.scheme == rest.substring(0, s1) } ?: return null
            val afterProto = rest.substring(s1 + 1)
            val s2 = afterProto.indexOf('/')
            val serverId = if (s2 < 0) afterProto else afterProto.substring(0, s2)
            if (serverId.isBlank()) return null
            val rawRel = if (s2 < 0) "" else afterProto.substring(s2 + 1)
            val segments = rawRel.split('/').filter { it.isNotEmpty() }.map {
                runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
            }
            if (segments.any { it == ".." || it == "." || it.contains('\\') || it.contains('/') }) return null
            val decodedRel = segments.joinToString("/")
            return ParsedNetworkPath(proto, serverId, decodedRel)
        }

        fun toJson(list: List<NetworkServer>): String {
            val arr = JSONArray()
            for (s in list) {
                arr.put(
                    JSONObject()
                        .put("id", s.id).put("name", s.name).put("protocol", s.protocol.name)
                        .put("host", s.host).put("port", s.port).put("share", s.share)
                        .put("basePath", s.basePath).put("username", s.username)
                        .put("password", s.password).put("domain", s.domain)
                )
            }
            return arr.toString()
        }

        fun fromJson(raw: String): List<NetworkServer> {
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            val out = ArrayList<NetworkServer>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val proto = runCatching { NetworkProtocol.valueOf(o.optString("protocol")) }.getOrNull() ?: continue
                val host = o.optString("host").trim()
                if (host.isBlank()) continue
                out += NetworkServer(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
                    name = o.optString("name").ifBlank { host },
                    protocol = proto,
                    host = host,
                    port = o.optInt("port", 0),
                    share = o.optString("share"),
                    basePath = o.optString("basePath"),
                    username = o.optString("username"),
                    password = o.optString("password"),
                    domain = o.optString("domain")
                )
            }
            return out
        }
    }
}
