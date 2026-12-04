package com.hongtian.seefox

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/** 登录 / 注册：用户名 + 密码 + 可选邀请码，成功后写入 token 与同步设备码 */
class AuthActivity : AppCompatActivity() {

    private var isRegister = false
    private lateinit var inputUser: EditText
    private lateinit var inputPass: EditText
    private lateinit var inputInvite: EditText
    private lateinit var btnSubmit: TextView
    private lateinit var btnSwitch: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_auth)
        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }
        inputUser = findViewById(R.id.inputUser)
        inputPass = findViewById(R.id.inputPass)
        inputInvite = findViewById(R.id.inputInvite)
        btnSubmit = findViewById(R.id.btnSubmit)
        btnSwitch = findViewById(R.id.btnSwitch)

        findViewById<TextView>(R.id.titleText).text = "登录"
        btnSubmit.setOnClickListener { submit() }
        btnSwitch.setOnClickListener {
            isRegister = !isRegister
            findViewById<TextView>(R.id.titleText).text = if (isRegister) "注册" else "登录"
            btnSubmit.text = if (isRegister) "注册并登录" else "登录"
            btnSwitch.text = if (isRegister) "已有账号？去登录" else "还没有账号？去注册"
            inputInvite.visibility = if (isRegister) View.VISIBLE else View.GONE
        }
    }

    private fun submit() {
        val user = inputUser.text.toString().trim()
        val pass = inputPass.text.toString()
        if (user.isEmpty() || pass.length < 6) {
            Toast.makeText(this, "用户名不能为空，密码至少 6 位", Toast.LENGTH_SHORT).show()
            return
        }
        btnSubmit.isEnabled = false
        val cb: (JSONObject?) -> Unit = { o ->
            btnSubmit.isEnabled = true
            if (o == null) {
                Toast.makeText(this, "网络异常，稍后再试", Toast.LENGTH_SHORT).show()
            } else if (o.optInt("ok") != 1) {
                Toast.makeText(this, o.optString("msg").ifBlank { "操作失败" }, Toast.LENGTH_SHORT).show()
            } else {
                saveSession(o)
                Toast.makeText(this, if (isRegister) "注册成功" else "登录成功", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        if (isRegister) {
            ApiClient.register(this, user, pass, inputInvite.text.toString().trim().uppercase(), cb)
        } else {
            ApiClient.login(this, user, pass, cb)
        }
    }

    private fun saveSession(o: JSONObject) {
        val prefs = getSharedPreferences("seefox_prefs", MODE_PRIVATE)
        prefs.edit()
            .putString("token", o.optString("token"))
            .putString("account_username", o.optString("username"))
            .putString("invite_code", o.optString("invite_code"))
            .putLong("invite_count", o.optLong("invite_count"))
            .putString("sync_device_id", o.optString("device_id").ifBlank { null })
            .apply()
        // 账号资料（网站会员）优先：服务端有独立昵称/头像就用它的
        val uname = o.optString("username")
        val nick = o.optString("nickname").trim()
        val avatar = o.optString("avatar").trim()
        if (nick.isNotBlank() && nick != uname) {
            prefs.edit().putString("nickname", nick).apply()
        } else {
            // 服务端还是默认昵称，把本地昵称推上去
            val local = prefs.getString("nickname", "").orEmpty()
            if (local.isNotBlank() && local != uname) {
                ApiClient.updateAccountProfile(o.optString("token"), local, "")
            } else if (local.isBlank()) {
                prefs.edit().putString("nickname", uname).apply()
            }
        }
        if (avatar.isNotBlank()) {
            val url = if (avatar.startsWith("http")) avatar else EnvConfig.host + "/" + avatar.trimStart('/')
            prefs.edit().putString("avatar_url", url)
                .putLong("avatar_ver", System.currentTimeMillis()).apply()
        }
    }
}
