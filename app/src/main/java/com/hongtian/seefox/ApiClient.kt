package com.hongtian.seefox

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * 站点后台接口（BadouCMS 自建，PHP + MySQL）。
 * 主域挂掉自动切备域，两域都失败时返回 false，调用方走本地暂存。
 */
object ApiClient {
    private val hosts: List<String> get() = listOf(EnvConfig.host)
    private val main = Handler(Looper.getMainLooper())

    fun deviceId(ctx: Context): String = try {
        // 登录后统一用账号首次注册的 device_id，换机也能取回收藏/评论/资料
        val sync = ctx.getSharedPreferences("seefox_prefs", Context.MODE_PRIVATE)
            .getString("sync_device_id", null)
        if (!sync.isNullOrBlank()) sync
        else Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
    } catch (e: Exception) {
        "unknown"
    }

    private fun post(path: String, body: JSONObject): Boolean {
        for (host in hosts) {
            try {
                val conn = URL("$host$path").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 5000
                conn.readTimeout = 8000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }
                val code = conn.responseCode
                val text = runCatching {
                    (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.use { s -> BufferedReader(InputStreamReader(s, "UTF-8")).readText() }
                }.getOrNull() ?: ""
                conn.disconnect()
                // 530/502 会返回 HTML 错误页，必须校验响应体确实是 JSON
                if (code in 200..299 && text.trimStart().startsWith("{")) return true
            } catch (e: Exception) {
                // 换下一个域名
            }
        }
        return false
    }

    /** 提交一条反馈，回调在主线程 */
    fun submitFeedback(ctx: Context, content: String, contact: String, cb: (Boolean) -> Unit) {
        Thread {
            val body = JSONObject().apply {
                put("device_id", deviceId(ctx))
                put("content", content)
                put("contact", contact)
                put("app_version", runCatching {
                    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
                }.getOrNull() ?: "")
            }
            val ok = post("/api_feedback.php", body)
            main.post { cb(ok) }
        }.start()
    }

    private fun get(path: String): String? {
        for (host in hosts) {
            try {
                val conn = URL("$host$path").openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 5000
                conn.readTimeout = 8000
                conn.setRequestProperty("Accept", "application/json")
                val code = conn.responseCode
                val text = runCatching {
                    (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.use { s -> BufferedReader(InputStreamReader(s, "UTF-8")).readText() }
                }.getOrNull()
                conn.disconnect()
                if (!text.isNullOrBlank()) return text
            } catch (e: Exception) {
                // 换下一个域名
            }
        }
        return null
    }

    private fun getJson(path: String): JSONObject? = runCatching {
        JSONObject(get(path) ?: return null)
    }.getOrNull()

    private fun postJson(path: String, body: JSONObject): JSONObject? {
        for (host in hosts) {
            try {
                val conn = URL("$host$path").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 5000
                conn.readTimeout = 10000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }
                val code = conn.responseCode
                val text = runCatching {
                    (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.use { s -> BufferedReader(InputStreamReader(s, "UTF-8")).readText() }
                }.getOrNull()
                conn.disconnect()
                if (code in 200..299 && !text.isNullOrBlank() && text.trimStart().startsWith("{")) {
                    return runCatching { JSONObject(text) }.getOrNull()
                }
            } catch (e: Exception) {
                // 换下一个域名
            }
        }
        return null
    }

    // ========== 资料同步 ==========
    /** 拉取服务端资料：{ok, nickname, avatar} */
    fun fetchProfile(ctx: Context, cb: (String?, String?) -> Unit) {
        Thread {
            val o = getJson("/api_profile.php?device_id=" + java.net.URLEncoder.encode(deviceId(ctx), "UTF-8"))
            val nick = o?.optString("nickname")?.takeIf { it.isNotBlank() }
            val avatar = o?.optString("avatar")?.takeIf { it.isNotBlank() }
            main.post { cb(nick, avatar) }
        }.start()
    }

    /** 保存昵称/头像到服务端，avatar 为空表示不改头像 */
    fun saveProfile(ctx: Context, nickname: String, avatarBase64: String?, cb: ((Boolean) -> Unit)? = null) {
        Thread {
            val body = JSONObject().apply {
                put("device_id", deviceId(ctx))
                put("nickname", nickname)
                if (!avatarBase64.isNullOrEmpty()) put("avatar", avatarBase64)
            }
            val o = postJson("/api_profile.php", body)
            cb?.let { main.post { it(o?.optInt("ok") == 1) } }
        }.start()
    }

    // ========== 收藏拉取 ==========
    fun fetchFavorites(ctx: Context, cb: (JSONArray?) -> Unit) {
        Thread {
            val o = getJson("/api_favorite.php?device_id=" + java.net.URLEncoder.encode(deviceId(ctx), "UTF-8"))
            main.post { cb(o?.optJSONArray("favorites")) }
        }.start()
    }

    // ========== 评论 ==========
    fun fetchComments(title: String, cb: (JSONArray?) -> Unit) {
        Thread {
            val o = getJson("/api_comments.php?title=" + java.net.URLEncoder.encode(title, "UTF-8"))
            main.post { cb(o?.optJSONArray("comments")) }
        }.start()
    }

    fun postComment(ctx: Context, title: String, content: String, nickname: String,
                    parentKey: String = "", cb: (Long) -> Unit) {
        Thread {
            val body = JSONObject().apply {
                put("device_id", deviceId(ctx))
                put("title", title)
                put("content", content)
                put("nickname", nickname)
                if (parentKey.isNotBlank()) put("parent_key", parentKey)
                // 带账号 token，站点据此把评论同步到网页文章评论区
                put("token", ctx.getSharedPreferences("seefox_prefs", Context.MODE_PRIVATE)
                    .getString("token", "") ?: "")
            }
            val o = postJson("/api_comments.php", body)
            main.post { cb(if (o?.optInt("ok") == 1) o.optLong("id") else 0L) }
        }.start()
    }

    // ========== 版本检查 ==========
    fun fetchVersion(cb: (JSONObject?) -> Unit) {
        Thread {
            val o = getJson("/api_version.php")
            main.post { cb(o) }
        }.start()
    }

    // ========== 账号 ==========
    fun register(ctx: Context, username: String, password: String, inviteCode: String, cb: (JSONObject?) -> Unit) {
        Thread {
            val body = JSONObject().apply {
                put("action", "register")
                put("username", username)
                put("password", password)
                put("invite_code", inviteCode)
                put("device_id", Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown")
            }
            val o = postJson("/api_auth.php", body)
            main.post { cb(o) }
        }.start()
    }

    fun login(ctx: Context, username: String, password: String, cb: (JSONObject?) -> Unit) {
        Thread {
            val body = JSONObject().apply {
                put("action", "login")
                put("username", username)
                put("password", password)
            }
            val o = postJson("/api_auth.php", body)
            main.post { cb(o) }
        }.start()
    }

    fun fetchMe(token: String, cb: (JSONObject?) -> Unit) {
        Thread {
            val o = getJson("/api_auth.php?token=" + java.net.URLEncoder.encode(token, "UTF-8"))
            main.post { cb(o) }
        }.start()
    }

    /** 把昵称/头像回写账号（网站会员资料），App 与站点保持同一份 */
    fun updateAccountProfile(token: String, nickname: String, avatar: String, cb: ((JSONObject?) -> Unit)? = null) {
        if (token.isBlank()) return
        Thread {
            val body = JSONObject().apply {
                put("action", "profile")
                put("token", token)
                if (nickname.isNotBlank()) put("nickname", nickname)
                if (avatar.isNotBlank()) put("avatar", avatar)
            }
            val o = postJson("/api_auth.php", body)
            cb?.let { main.post { it(o) } }
        }.start()
    }

    // ========== 站点公告 ==========
    fun fetchNotices(cb: (JSONArray?) -> Unit) {
        Thread {
            val o = getJson("/api_notice.php")
            main.post { cb(o?.optJSONArray("notices")) }
        }.start()
    }

    /** 把本地收藏整份同步到站点（按标题去重，服务端做 upsert） */
    fun syncFavorites(ctx: Context, list: List<SoftwareArticle>, cb: ((Boolean) -> Unit)? = null) {
        if (list.isEmpty()) return
        Thread {
            val arr = JSONArray()
            list.forEach {
                arr.put(JSONObject().apply {
                    put("title", it.title)
                    put("category", it.category)
                    put("date", it.date)
                    put("cover", it.cover)
                })
            }
            val body = JSONObject().apply {
                put("device_id", deviceId(ctx))
                put("favorites", arr)
            }
            val ok = post("/api_favorite.php", body)
            if (cb != null) main.post { cb(ok) }
        }.start()
    }
}
