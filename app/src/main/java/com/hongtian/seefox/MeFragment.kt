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

        v.findViewById<View>(R.id.rowFavorites)?.setOnClickListener { open(FavoritesActivity::class.java) }
        v.findViewById<View>(R.id.rowHistory)?.setOnClickListener { open(HistoryActivity::class.java) }
        v.findViewById<View>(R.id.rowComments)?.setOnClickListener { open(MyCommentsActivity::class.java) }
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
    }

    private fun loadAvatar() {
        val v = root ?: return
        val img = v.findViewById<ImageView>(R.id.avatarImg)
        val letter = v.findViewById<TextView>(R.id.avatarLetter)
        val path = prefs.getString("avatar_path", null)
        if (path != null && File(path).exists()) {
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
                    root?.findViewById<TextView>(R.id.nicknameText)?.text = newName
                    loadAvatar()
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
        val envLabel = if (EnvConfig.isTest) "测试环境" else "正式环境"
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
