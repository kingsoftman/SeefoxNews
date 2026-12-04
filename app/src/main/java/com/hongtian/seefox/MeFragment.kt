package com.hongtian.seefox

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.bumptech.glide.Glide
import java.io.File

class MeFragment : Fragment() {
    private lateinit var prefs: SharedPreferences
    private var root: View? = null

    // 选头像后立刻拷贝到 filesDir，避免下次启动 uri 权限失效
    private val pickAvatar = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            val target = File(requireContext().filesDir, "avatar.jpg")
            requireContext().contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { out -> input.copyTo(out) }
            }
            prefs.edit().putString("avatar_path", target.absolutePath).apply()
            loadAvatar()
            Toast.makeText(context, "头像已更新", Toast.LENGTH_SHORT).show()
            uploadAvatar(target)
        } catch (e: Exception) {
            Toast.makeText(context, "换头像失败：" + e.message, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val v = i.inflate(R.layout.fragment_me, c, false)
        root = v
        prefs = requireContext().getSharedPreferences("seefox_prefs", Activity.MODE_PRIVATE)

        v.findViewById<TextView>(R.id.nicknameText)?.text = prefs.getString("nickname", "小书包")
        v.findViewById<TextView>(R.id.editNicknameBtn)?.setOnClickListener { showEditNicknameDialog() }
        v.findViewById<TextView>(R.id.nicknameText)?.setOnClickListener { showEditNicknameDialog() }
        v.findViewById<View>(R.id.avatarLayout)?.setOnClickListener { pickAvatar.launch("image/*") }

        v.findViewById<View>(R.id.rowAccount)?.setOnClickListener { onAccountClick() }
        v.findViewById<View>(R.id.rowMessages)?.setOnClickListener {
            startActivity(Intent(requireContext(), MainActivity::class.java).putExtra("goto_tab", 3))
        }
        v.findViewById<View>(R.id.rowInvite)?.setOnClickListener { showInvite() }
        v.findViewById<View>(R.id.rowFavorites)?.setOnClickListener { open(FavoritesActivity::class.java) }
        v.findViewById<View>(R.id.rowHistory)?.setOnClickListener { open(HistoryActivity::class.java) }
        v.findViewById<View>(R.id.rowComments)?.setOnClickListener { open(MyCommentsActivity::class.java) }
        v.findViewById<View>(R.id.rowDownloads)?.setOnClickListener { open(DownloadsActivity::class.java) }
        v.findViewById<View>(R.id.rowShareApp)?.setOnClickListener { shareApp() }
        v.findViewById<View>(R.id.rowRate)?.setOnClickListener { rateApp() }
        v.findViewById<View>(R.id.rowFeedback)?.setOnClickListener { open(FeedbackActivity::class.java) }
        v.findViewById<View>(R.id.rowSettings)?.setOnClickListener { open(SettingsActivity::class.java) }
        v.findViewById<View>(R.id.rowAbout)?.setOnClickListener { showAbout() }

        v.findViewById<View>(R.id.statFavorites)?.setOnClickListener { open(FavoritesActivity::class.java) }
        v.findViewById<View>(R.id.statComments)?.setOnClickListener { open(MyCommentsActivity::class.java) }
        v.findViewById<View>(R.id.statHistory)?.setOnClickListener { open(HistoryActivity::class.java) }

        loadAvatar()
        return v
    }

    override fun onResume() {
        super.onResume()
        refreshStats()
        loadAvatar()
        root?.findViewById<TextView>(R.id.nicknameText)?.text = prefs.getString("nickname", "小书包")
        refreshAccountUi()
        pullProfile()
        pullAccount()
    }

    /** 有 token 时刷新账号信息（邀请人数、绑定设备码、昵称头像） */
    private fun pullAccount() {
        val token = prefs.getString("token", "") ?: ""
        if (token.isBlank()) return
        ApiClient.fetchMe(token) { o ->
            if (!isAdded || o == null) return@fetchMe
            if (o.optInt("ok") != 1) {
                // token 失效：本地不再假装已登录，引导重新登录
                val msg = o.optString("msg")
                if (msg.contains("token")) {
                    prefs.edit().remove("token").remove("account_username")
                        .remove("invite_code").remove("invite_count").apply()
                    refreshAccountUi()
                }
                return@fetchMe
            }
            val uname = o.optString("username")
            prefs.edit()
                .putString("account_username", uname)
                .putString("invite_code", o.optString("invite_code"))
                .putLong("invite_count", o.optLong("invite_count"))
                .putString("sync_device_id", o.optString("device_id").ifBlank { null })
                .apply()

            // 账号（网站会员）资料为准：服务端有昵称/头像就用服务端的
            var uiChanged = false
            val nick = o.optString("nickname").trim()
            if (nick.isNotBlank() && nick != uname) {
                if (nick != prefs.getString("nickname", "")) {
                    prefs.edit().putString("nickname", nick).apply()
                    DBHelper.getInstance(requireContext()).setProfile("nickname", nick)
                    root?.findViewById<TextView>(R.id.nicknameText)?.text = nick
                    uiChanged = true
                }
            } else {
                // 服务端还没独立昵称（空或等于用户名）：把本地昵称推上去，两边对齐
                val local = prefs.getString("nickname", "").orEmpty()
                if (local.isNotBlank() && local != uname) {
                    ApiClient.updateAccountProfile(token, local, "")
                }
            }
            val av = o.optString("avatar").trim()
            if (av.isNotBlank()) {
                val url = if (av.startsWith("http")) av else EnvConfig.host + "/" + av.trimStart('/')
                // 同路径换图时 URL 不变，用服务端文件时间戳判断是否换了
                val ts = o.optLong("avatar_ts", 0L)
                val oldTs = prefs.getLong("avatar_ts", 0L)
                if (url != prefs.getString("avatar_url", "") || (ts > 0 && ts != oldTs)) {
                    prefs.edit().putString("avatar_url", url)
                        .putLong("avatar_ts", ts)
                        .putLong("avatar_ver", if (ts > 0) ts else System.currentTimeMillis()).apply()
                    DBHelper.getInstance(requireContext()).setProfile("avatar_url", url)
                    uiChanged = true
                }
            }
            refreshAccountUi()
            if (uiChanged) loadAvatar()
        }
    }

    /** 账号 / 消息未读 / 邀请码三行状态 */
    private fun refreshAccountUi() {
        val v = root ?: return
        val username = prefs.getString("account_username", "") ?: ""
        v.findViewById<TextView>(R.id.accountState)?.text =
            if (username.isBlank()) "未登录 ›" else "$username ›"

        // 徽标跟着登录状态走，不再固定写「本地账号」
        v.findViewById<TextView>(R.id.accountBadge)?.text =
            if (username.isBlank()) "本地账号" else "已登录"

        val unread = DBHelper.getInstance(requireContext()).countUnreadNotices()
        v.findViewById<TextView>(R.id.msgBadge)?.text =
            if (unread > 0) "$unread 条未读 ›" else "›"

        val invite = prefs.getString("invite_code", "") ?: ""
        v.findViewById<TextView>(R.id.inviteState)?.text =
            if (username.isBlank()) "登录后可用" else "$invite · 已邀 ${prefs.getLong("invite_count", 0)} 人"
    }

    private fun onAccountClick() {
        val username = prefs.getString("account_username", "") ?: ""
        if (username.isBlank()) {
            startActivity(Intent(requireContext(), AuthActivity::class.java))
            return
        }
        AlertDialog.Builder(requireContext())
            .setTitle("账号")
            .setMessage("当前登录：$username\n邀请码：${prefs.getString("invite_code", "")}")
            .setPositiveButton("退出登录") { _, _ ->
                prefs.edit().remove("token").remove("account_username")
                    .remove("invite_code").remove("invite_count").apply()
                Toast.makeText(context, "已退出登录，本地数据保留", Toast.LENGTH_SHORT).show()
                refreshAccountUi()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun showInvite() {
        val username = prefs.getString("account_username", "") ?: ""
        if (username.isBlank()) {
            Toast.makeText(context, "登录后才能使用邀请码", Toast.LENGTH_SHORT).show()
            startActivity(Intent(requireContext(), AuthActivity::class.java))
            return
        }
        val code = prefs.getString("invite_code", "") ?: ""
        AlertDialog.Builder(requireContext())
            .setTitle("邀请好友")
            .setMessage("我的邀请码：$code\n已邀请 ${prefs.getLong("invite_count", 0)} 人\n\n好友注册时填这个码即算你邀请成功。")
            .setPositiveButton("复制邀请码") { _, _ ->
                val cm = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("invite", code))
                Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    /** 从站点拉回昵称 / 头像，换机后资料还在（未登录时才用设备维度资料） */
    private fun pullProfile() {
        // 已登录：昵称/头像以账号（网站会员）为准，别让设备维度的旧昵称盖回去
        if ((prefs.getString("token", "") ?: "").isNotBlank()) return
        ApiClient.fetchProfile(requireContext()) { nick, avatar ->
            if (!isAdded) return@fetchProfile
            if (!nick.isNullOrBlank() && nick != prefs.getString("nickname", "")) {
                prefs.edit().putString("nickname", nick).apply()
                DBHelper.getInstance(requireContext()).setProfile("nickname", nick)
                root?.findViewById<TextView>(R.id.nicknameText)?.text = nick
            }
            if (!avatar.isNullOrBlank()) {
                prefs.edit().putString("avatar_url", avatar).apply()
                DBHelper.getInstance(requireContext()).setProfile("avatar_url", avatar)
            }
            loadAvatar()
        }
    }

    /** 头像压到 512px、JPEG 80 后传站点 */
    private fun uploadAvatar(file: File) {
        Thread {
            val bytes = runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                var sample = 1
                while (opts.outWidth / sample > 512 || opts.outHeight / sample > 512) sample *= 2
                val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                val out = java.io.ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
                out.toByteArray()
            }.getOrNull() ?: return@Thread
            val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            val nick = prefs.getString("nickname", "小书包") ?: "小书包"
            ApiClient.saveProfile(requireContext(), nick, b64) { ok ->
                if (ok) {
                    val safe = ApiClient.deviceId(requireContext()).replace(Regex("[^A-Za-z0-9_-]"), "")
                    val url = "${EnvConfig.host}/avatars/$safe.jpg?v=${System.currentTimeMillis()}"
                    prefs.edit().putString("avatar_url", url).apply()
                    // 头像地址写回账号，网站会员资料同步换图
                    val token = prefs.getString("token", "") ?: ""
                    if (token.isNotBlank()) ApiClient.updateAccountProfile(token, nick, url)
                    loadAvatar()
                }
            }
        }.start()
    }

    private fun loadAvatar() {
        val v = root ?: return
        val img = v.findViewById<ImageView>(R.id.avatarImg)
        val letter = v.findViewById<TextView>(R.id.avatarLetter)
        val path = prefs.getString("avatar_path", null)
        val remote = prefs.getString("avatar_url", null)
        val ver = prefs.getLong("avatar_ver", 0L)
        // 账号头像（网站会员）优先：换机、网站改头像都能同步过来
        if (!remote.isNullOrBlank()) {
            img.visibility = View.VISIBLE
            letter.visibility = View.GONE
            Glide.with(this).load(remote)
                .signature(com.bumptech.glide.signature.ObjectKey("$remote#$ver"))
                .circleCrop().override(144, 144).into(img)
        } else if (path != null && File(path).exists()) {
            img.visibility = View.VISIBLE
            letter.visibility = View.GONE
            Glide.with(this).load(File(path)).circleCrop().override(144, 144).into(img)
        } else {
            img.visibility = View.GONE
            letter.visibility = View.VISIBLE
            val name = prefs.getString("nickname", "小书包") ?: "小书包"
            letter.text = if (name.isBlank()) "书" else name.substring(0, 1)
        }
    }

    private fun refreshStats() {
        val v = root ?: return
        val db = DBHelper.getInstance(requireContext())
        v.findViewById<TextView>(R.id.favoriteCount)?.text = db.countFavorites().toString()
        v.findViewById<TextView>(R.id.commentCount)?.text = db.countComments().toString()
        v.findViewById<TextView>(R.id.historyCount)?.text = db.countHistory().toString()

        // 设备短码 + 使用天数，替代原来写死的 “ID: 88888888 · 已加入 328 天”
        val androidId = try {
            Settings.Secure.getString(requireContext().contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
        } catch (e: Exception) { "unknown" }
        val shortId = androidId.takeLast(8).uppercase()
        val firstRun = prefs.getLong("first_run", 0L).let {
            if (it == 0L) {
                val now = System.currentTimeMillis()
                prefs.edit().putLong("first_run", now).apply()
                now
            } else it
        }
        val days = (System.currentTimeMillis() - firstRun) / (24 * 3600 * 1000L) + 1
        v.findViewById<TextView>(R.id.userMetaText)?.text = "设备 $shortId · 已使用 $days 天"
    }

    private fun open(cls: Class<*>) {
        startActivity(Intent(requireContext(), cls))
    }

    private fun shareApp() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "极安 · 刷机资讯")
            putExtra(Intent.EXTRA_TEXT, "极安 —— 只做刷机与搞机资讯的轻量客户端\n${EnvConfig.host}")
        }
        runCatching { startActivity(Intent.createChooser(send, "分享给")) }
            .onFailure { Toast.makeText(context, "没有可用的分享应用", Toast.LENGTH_SHORT).show() }
    }

    private fun rateApp() {
        val pkg = requireContext().packageName
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
        val ok = runCatching { startActivity(market) }.isSuccess ||
                runCatching { startActivity(web) }.isSuccess
        if (!ok) Toast.makeText(context, "当前设备没有应用市场", Toast.LENGTH_SHORT).show()
    }

    private fun showEditNicknameDialog() {
        val input = EditText(context)
        input.setText(prefs.getString("nickname", "小书包"))
        input.setSelection(input.text.length)
        AlertDialog.Builder(requireContext())
            .setTitle("修改昵称")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) {
                    prefs.edit().putString("nickname", newName).apply()
                    DBHelper.getInstance(requireContext()).setProfile("nickname", newName)
                    root?.findViewById<TextView>(R.id.nicknameText)?.text = newName
                    loadAvatar()
                    ApiClient.saveProfile(requireContext(), newName, null)
                    // 同步到账号（网站会员资料），网站那边昵称一起变
                    val token = prefs.getString("token", "") ?: ""
                    if (token.isNotBlank()) ApiClient.updateAccountProfile(token, newName, "")
                    Toast.makeText(context, "昵称修改成功", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showAbout() {
        val version = try {
            requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName
        } catch (e: Exception) { "1.0" }
        val envLabel = getString(R.string.env_label)
        AlertDialog.Builder(requireContext())
            .setTitle("关于极安")
            .setMessage(
                "极安 v$version（$envLabel）\n\n" +
                "一个只做刷机与搞机资讯的轻量客户端。\n" +
                "数据来自自建站点，收藏、历史、评论全部保存在手机本地。\n\n" +
                "站点：${EnvConfig.hostName}\n" +
                "开源：github.com/kingsoftman/SeefoxNews"
            )
            .setPositiveButton("知道了", null)
            .show()
    }
}
