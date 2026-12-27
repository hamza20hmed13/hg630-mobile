package com.example.hg630

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

object Prefs {
    private var sp: SharedPreferences? = null
    val names = mutableMapOf<String, String>()

    fun init(ctx: Context) {
        if (sp == null) {
            sp = ctx.applicationContext.getSharedPreferences("hg630", Context.MODE_PRIVATE)
            loadNames()
        }
    }

    private fun loadNames() {
        try {
            val o = JSONObject(sp!!.getString("names", "{}") ?: "{}")
            names.clear()
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                names[k] = o.getString(k)
            }
        } catch (_: Exception) {}
    }

    fun saveNames() {
        val o = JSONObject()
        names.forEach { (k, v) -> o.put(k, v) }
        sp?.edit()?.putString("names", o.toString())?.apply()
    }

    var user: String
        get() = sp?.getString("user", "admin") ?: "admin"
        set(v) { sp?.edit()?.putString("user", v)?.apply() }

    var password: String
        get() = sp?.getString("password", "") ?: ""
        set(v) { sp?.edit()?.putString("password", v)?.apply() }

    var onlineOnly: Boolean
        get() = sp?.getBoolean("online_only", false) ?: false
        set(v) { sp?.edit()?.putBoolean("online_only", v)?.apply() }

    fun clearCredentials() {
        sp?.edit()?.remove("user")?.remove("password")?.apply()
    }
}
