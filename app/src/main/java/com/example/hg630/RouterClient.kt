package com.example.hg630

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class RouterClient {
    private var baseUrl = "https://192.168.1.1"
    private var useHttp = false
    private var cookies = ""
    private var credentials: Pair<String, String>? = null

    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
        override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    private val sslContext: SSLContext = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
    }
    private val legacyFactory = LegacyTlsFactory(sslContext.socketFactory)

    private fun open(path: String, method: String = "GET", body: String? = null): HttpURLConnection {
        val url = URL(baseUrl + path)
        val conn: HttpURLConnection = if (!useHttp) {
            (url.openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = legacyFactory
                hostnameVerifier = HostnameVerifier { _, _ -> true }
            }
        } else {
            url.openConnection() as HttpURLConnection
        }
        conn.requestMethod = method
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        if (cookies.isNotEmpty()) conn.setRequestProperty("Cookie", cookies)
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray()) }
        }
        return conn
    }

    private fun captureCookies(conn: HttpURLConnection) {
        val fields = conn.headerFields ?: return
        val sc = fields["Set-Cookie"] ?: return
        val map = cookies.split(";").mapNotNull {
            val kv = it.trim().split("=", limit = 2)
            if (kv.size == 2) kv[0] to kv[1] else null
        }.toMap().toMutableMap()
        sc.forEach { line ->
            val pair = line.split(";").first().split("=", limit = 2)
            if (pair.size == 2) map[pair[0].trim()] = pair[1].trim()
        }
        cookies = map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun readResponse(conn: HttpURLConnection): String {
        captureCookies(conn)
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val text = stream.bufferedReader().use { it.readText() }
        conn.disconnect()
        return text
    }

    private fun unwrap(text: String): String {
        var s = text.trim()
        if (s.startsWith("while(1);")) {
            s = s.removePrefix("while(1);").trim()
            if (s.startsWith("/*")) s = s.removePrefix("/*")
            if (s.endsWith("*/")) s = s.removeSuffix("*/")
            s = s.trim()
        }
        return s
    }

    private fun parseWrapped(text: String): JSONObject = JSONObject(unwrap(text))
    private fun parseArray(text: String): JSONArray = JSONArray(unwrap(text))

    private fun getCsrf(): Pair<String, String> {
        val conn = open("/", "GET")
        val page = readResponse(conn)
        val p = Regex("""name="csrf_param"\s+content="([^"]+)"""").find(page)?.groupValues?.get(1)
            ?: throw RuntimeException("csrf_param not found")
        val t = Regex("""name="csrf_token"\s+content="([^"]+)"""").find(page)?.groupValues?.get(1)
            ?: throw RuntimeException("csrf_token not found")
        return p to t
    }

    fun login(user: String, password: String) {
        try {
            doLogin(user, password)
        } catch (e: Exception) {
            if (!useHttp) {
                useHttp = true
                baseUrl = "http://192.168.1.1"
                cookies = ""
                doLogin(user, password)
            } else {
                throw e
            }
        }
        credentials = user to password
    }

    private fun doLogin(user: String, password: String) {
        val (param, token) = getCsrf()
        val inner = Base64.encodeToString(sha256Bytes(password), Base64.NO_WRAP)
        val hashed = sha256Hex(user + inner + param + token)
        val body = JSONObject().apply {
            put("csrf", JSONObject().apply {
                put("csrf_param", param)
                put("csrf_token", token)
            })
            put("data", JSONObject().apply {
                put("UserName", user)
                put("Password", hashed)
            })
        }.toString()
        val conn = open("/api/system/user_login", "POST", body)
        val resp = parseWrapped(readResponse(conn))
        if (resp.optString("errorCategory") != "ok") {
            throw RuntimeException("Login failed: ${resp.optString("errorCategory")}")
        }
    }

    private fun loginSaved() {
        val c = credentials ?: throw RuntimeException("Not logged in")
        doLogin(c.first, c.second)
    }

    private fun sha256Bytes(s: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())

    private fun sha256Hex(s: String): String =
        sha256Bytes(s).joinToString("") { "%02x".format(it) }

    private fun getWithRetry(path: String): String {
        for (attempt in 1..2) {
            try {
                val conn = open(path, "GET")
                val text = readResponse(conn)
                val trimmed = text.trim()
                if (trimmed.startsWith("[") || trimmed.startsWith("while(1);")) return text
            } catch (_: Exception) {}
            if (attempt == 1) loginSaved()
        }
        throw RuntimeException("Could not read $path")
    }

    fun hosts(): List<Device> {
        val arr = parseArray(getWithRetry("/api/system/HostInfo"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Device(
                hostName = o.optString("HostName"),
                mac = o.optString("MACAddress").uppercase(),
                ip = o.optString("IPAddress"),
                active = o.optBoolean("Active", false),
                interfaceName = o.optString("Layer2Interface"),
                rssi = o.optString("Rssi")
            )
        }
    }

    fun allowedMacs(): Set<String> {
        val arr = parseArray(getWithRetry("/api/ntwk/wlanfilterone"))
        val set = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val rule = arr.getJSONObject(i)
            val macs = rule.optJSONArray("MACAddresses") ?: continue
            for (j in 0 until macs.length()) {
                val m = macs.getJSONObject(j).optString("MACAddress").uppercase()
                if (m.isNotEmpty()) set.add(m)
            }
        }
        return set
    }

    fun setAllowed(mac: String, allow: Boolean): Boolean {
        val arr = parseArray(getWithRetry("/api/ntwk/wlanfilterone"))
        for (i in 0 until arr.length()) {
            val rule = arr.getJSONObject(i)
            if (rule.optInt("MacFilterPolicy", 0) != 1) {
                throw RuntimeException("Router is not in Only Allow mode")
            }
            val name = rule.optString("Name")
            val macs = mutableListOf<String>()
            val macArr = rule.optJSONArray("MACAddresses") ?: JSONArray()
            for (j in 0 until macArr.length()) {
                val m = macArr.getJSONObject(j).optString("MACAddress").uppercase()
                if (m.isNotEmpty()) macs.add(m)
            }
            if (allow && name == "SSID1" && mac !in macs) {
                macs.add(mac)
                saveRule(rule, macs)
            } else if (!allow && mac in macs) {
                macs.remove(mac)
                if (macs.isEmpty()) throw RuntimeException("Cannot leave allow list empty")
                saveRule(rule, macs)
            }
        }
        Thread.sleep(2000)
        val now = allowedMacs()
        return if (allow) mac in now else mac !in now
    }

    private fun saveRule(rule: JSONObject, macs: List<String>) {
        val (param, token) = getCsrf()
        val filters = JSONArray()
        macs.forEach { filters.put(JSONObject().put("MACAddress", it)) }
        val body = JSONObject().apply {
            put("csrf", JSONObject().apply {
                put("csrf_param", param)
                put("csrf_token", token)
            })
            put("data", JSONObject().apply {
                put("ID", rule.getString("ID"))
                put("FrequencyBand", rule.optString("FrequencyBand", "2.4GHz"))
                put("MACAddressControlEnabled", true)
                put("MacFilterPolicy", 1)
                put("MacFilters", filters)
            })
        }.toString()
        val conn = open("/api/ntwk/wlanfilterone", "POST", body)
        val resp = parseWrapped(readResponse(conn))
        if (resp.optInt("errcode", 0) != 0) {
            throw RuntimeException("Router rejected save: ${resp.optInt("errcode")}")
        }
    }
}

class LegacyTlsFactory(private val delegate: SSLSocketFactory) : SSLSocketFactory() {
    private val protocols = arrayOf("TLSv1", "TLSv1.1", "TLSv1.2")
    override fun getDefaultCipherSuites() = delegate.defaultCipherSuites
    override fun getSupportedCipherSuites() = delegate.supportedCipherSuites

    private fun setup(s: SSLSocket): SSLSocket {
        val supported = s.supportedProtocols.toSet()
        s.enabledProtocols = protocols.filter { it in supported }.toTypedArray()
        return s
    }

    override fun createSocket(): Socket = setup(delegate.createSocket() as SSLSocket)
    override fun createSocket(s: Socket?, h: String?, p: Int, a: Boolean): Socket =
        setup(delegate.createSocket(s, h, p, a) as SSLSocket)
    override fun createSocket(h: String?, p: Int): Socket =
        setup(delegate.createSocket(h, p) as SSLSocket)
    override fun createSocket(h: String?, p: Int, lh: InetAddress?, lp: Int): Socket =
        setup(delegate.createSocket(h, p, lh, lp) as SSLSocket)
    override fun createSocket(h: InetAddress?, p: Int): Socket =
        setup(delegate.createSocket(h, p) as SSLSocket)
    override fun createSocket(a: InetAddress?, p: Int, la: InetAddress?, lp: Int): Socket =
        setup(delegate.createSocket(a, p, la, lp) as SSLSocket)
}