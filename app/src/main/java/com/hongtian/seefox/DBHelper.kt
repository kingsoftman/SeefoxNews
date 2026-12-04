package com.hongtian.seefox

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class DBHelper(context: Context) : SQLiteOpenHelper(context, "seefox.db", null, 5) {

    companion object {
        @Volatile
        private var instance: DBHelper? = null

        fun getInstance(context: Context): DBHelper {
            return instance ?: synchronized(this) {
                instance ?: DBHelper(context.applicationContext).also { instance = it }
            }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        createTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 只补建缺失的表，绝不 DROP，避免把用户的收藏/评论清掉
        createTables(db)
        // v3：评论加同步字段（老库需要 ALTER，失败说明已存在）
        runCatching { db.execSQL("ALTER TABLE comments ADD COLUMN synced INTEGER DEFAULT 0") }
        runCatching { db.execSQL("ALTER TABLE comments ADD COLUMN remote_id INTEGER DEFAULT 0") }
        // v5：评论记录父节点，本地也能还原楼层
        runCatching { db.execSQL("ALTER TABLE comments ADD COLUMN parent_key TEXT") }
    }

    private fun createTables(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS users (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                username TEXT,
                avatar TEXT,
                created_at INTEGER
            )
        """)
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT
            )
        """)
        // 评论按标题归属，标题是最稳定的键（接口 id 每次重排会变）
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS comments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                news_title TEXT,
                content TEXT,
                username TEXT,
                created_at INTEGER,
                synced INTEGER DEFAULT 0,
                remote_id INTEGER DEFAULT 0,
                parent_key TEXT
            )
        """)
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS news (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT,
                content TEXT,
                source TEXT,
                image_url TEXT,
                category TEXT,
                created_at INTEGER
            )
        """)
        // 收藏
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS favorites (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT UNIQUE,
                article_id INTEGER,
                category TEXT,
                date TEXT,
                cover TEXT,
                html TEXT,
                saved_at INTEGER
            )
        """)
        // 浏览历史
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT UNIQUE,
                article_id INTEGER,
                category TEXT,
                date TEXT,
                cover TEXT,
                html TEXT,
                viewed_at INTEGER
            )
        """)
        // 意见反馈，synced=0 表示还没提交到站点
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS feedback (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                content TEXT,
                contact TEXT,
                created_at INTEGER,
                synced INTEGER DEFAULT 0
            )
        """)
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_comments_title ON comments(news_title)")
        // 轻账号资料（昵称 / 头像 / 设备码），存服务端也能拉回来，换机不丢
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS profile (
                key TEXT PRIMARY KEY,
                value TEXT
            )
        """)
        // 下载记录（壁纸 / 图片）
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS downloads (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT,
                url TEXT,
                created_at INTEGER
            )
        """)
        // 消息中心：本地产生的提醒（新文章、评论同步结果等），与站点公告合并展示
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS notices (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT,
                content TEXT,
                link TEXT,
                type TEXT,
                created_at INTEGER,
                is_read INTEGER DEFAULT 0
            )
        """)
    }

    // ========== 评论 ==========
    fun addComment(newsTitle: String, content: String, username: String = "我", parentKey: String = ""): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("news_title", newsTitle)
            put("content", content)
            put("username", username)
            put("created_at", System.currentTimeMillis())
            put("parent_key", parentKey)
        }
        return db.insert("comments", null, values)
    }

    fun getComments(newsTitle: String): List<Map<String, String>> {
        val db = readableDatabase
        val cursor = db.rawQuery(
            "SELECT id, content, username, created_at, COALESCE(parent_key,'') AS pk FROM comments " +
                "WHERE news_title = ? ORDER BY created_at DESC",
            arrayOf(newsTitle)
        )
        val list = mutableListOf<Map<String, String>>()
        while (cursor.moveToNext()) {
            val id = cursor.getLong(cursor.getColumnIndexOrThrow("id"))
            list.add(mapOf(
                "key" to "a$id",
                "parent_key" to cursor.getString(cursor.getColumnIndexOrThrow("pk")),
                "content" to cursor.getString(cursor.getColumnIndexOrThrow("content")),
                "username" to cursor.getString(cursor.getColumnIndexOrThrow("username")),
                "created_at" to cursor.getString(cursor.getColumnIndexOrThrow("created_at"))
            ))
        }
        cursor.close()
        return list
    }

    /** 我在所有文章下发的评论（我的评论页用） */
    fun getAllComments(): List<Map<String, String>> {
        val db = readableDatabase
        val cursor = db.rawQuery(
            "SELECT id, news_title, content, created_at, COALESCE(parent_key,'') AS pk, " +
                "COALESCE(remote_id,0) AS rid FROM comments ORDER BY created_at DESC", null
        )
        val list = mutableListOf<Map<String, String>>()
        while (cursor.moveToNext()) {
            val id = cursor.getLong(cursor.getColumnIndexOrThrow("id"))
            val rid = cursor.getLong(cursor.getColumnIndexOrThrow("rid"))
            list.add(mapOf(
                "id" to id.toString(),
                "key" to if (rid > 0) "w$rid" else "a$id",
                "parent_key" to (cursor.getString(cursor.getColumnIndexOrThrow("pk")) ?: ""),
                "title" to (cursor.getString(cursor.getColumnIndexOrThrow("news_title")) ?: ""),
                "content" to (cursor.getString(cursor.getColumnIndexOrThrow("content")) ?: ""),
                "created_at" to cursor.getLong(cursor.getColumnIndexOrThrow("created_at")).toString()
            ))
        }
        cursor.close()
        return list
    }

    fun deleteComment(id: Long) {
        writableDatabase.delete("comments", "id = ?", arrayOf(id.toString()))
    }

    fun countComments(): Int = count("comments")

    /** 标记某条本地评论已同步到站点 */
    fun markCommentSynced(id: Long, remoteId: Long = 0L) {
        val values = ContentValues().apply {
            put("synced", 1)
            put("remote_id", remoteId)
        }
        writableDatabase.update("comments", values, "id = ?", arrayOf(id.toString()))
    }

    /** 还没同步到站点的评论，联网后补传（带父节点，补传时楼层关系不丢） */
    fun getUnsyncedComments(): List<Map<String, String>> {
        val cursor = readableDatabase.rawQuery(
            "SELECT id, news_title, content, COALESCE(parent_key,'') AS pk FROM comments " +
                "WHERE COALESCE(synced,0) = 0 ORDER BY created_at ASC", null
        )
        val list = mutableListOf<Map<String, String>>()
        while (cursor.moveToNext()) {
            list.add(mapOf(
                "id" to cursor.getLong(0).toString(),
                "title" to (cursor.getString(1) ?: ""),
                "content" to (cursor.getString(2) ?: ""),
                "parent_key" to (cursor.getString(3) ?: "")
            ))
        }
        cursor.close()
        return list
    }

    // ========== 资料（轻账号） ==========
    fun setProfile(key: String, value: String) {
        val values = ContentValues().apply { put("key", key); put("value", value) }
        writableDatabase.insertWithOnConflict("profile", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getProfile(key: String, default: String = ""): String {
        val cursor = readableDatabase.rawQuery("SELECT value FROM profile WHERE key = ?", arrayOf(key))
        val v = if (cursor.moveToFirst()) cursor.getString(0) else default
        cursor.close()
        return v ?: default
    }

    // ========== 下载记录 ==========
    fun addDownload(title: String, url: String) {
        val values = ContentValues().apply {
            put("title", title)
            put("url", url)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("downloads", null, values)
    }

    fun getDownloads(): List<Map<String, String>> {
        val cursor = readableDatabase.rawQuery(
            "SELECT title, url, created_at FROM downloads ORDER BY created_at DESC LIMIT 300", null
        )
        val list = mutableListOf<Map<String, String>>()
        while (cursor.moveToNext()) {
            list.add(mapOf(
                "title" to (cursor.getString(0) ?: ""),
                "url" to (cursor.getString(1) ?: ""),
                "created_at" to cursor.getLong(2).toString()
            ))
        }
        cursor.close()
        return list
    }

    fun countDownloads(): Int = count("downloads")

    // ========== 消息中心 ==========
    fun addNotice(title: String, content: String, link: String = "", type: String = "local") {
        val values = ContentValues().apply {
            put("title", title)
            put("content", content)
            put("link", link)
            put("type", type)
            put("created_at", System.currentTimeMillis())
            put("is_read", 0)
        }
        writableDatabase.insert("notices", null, values)
        // 只留最近 100 条
        writableDatabase.execSQL(
            "DELETE FROM notices WHERE id NOT IN (SELECT id FROM notices ORDER BY created_at DESC LIMIT 100)"
        )
    }

    fun getNotices(): List<Map<String, String>> {
        val cursor = readableDatabase.rawQuery(
            "SELECT id, title, content, link, type, created_at, is_read FROM notices ORDER BY created_at DESC", null
        )
        val list = mutableListOf<Map<String, String>>()
        while (cursor.moveToNext()) {
            list.add(mapOf(
                "id" to cursor.getLong(0).toString(),
                "title" to (cursor.getString(1) ?: ""),
                "content" to (cursor.getString(2) ?: ""),
                "link" to (cursor.getString(3) ?: ""),
                "type" to (cursor.getString(4) ?: ""),
                "created_at" to cursor.getLong(5).toString(),
                "is_read" to cursor.getInt(6).toString()
            ))
        }
        cursor.close()
        return list
    }

    fun countUnreadNotices(): Int {
        val cursor = readableDatabase.rawQuery("SELECT COUNT(*) FROM notices WHERE is_read = 0", null)
        val n = if (cursor.moveToFirst()) cursor.getInt(0) else 0
        cursor.close()
        return n
    }

    fun markNoticesRead() {
        writableDatabase.execSQL("UPDATE notices SET is_read = 1")
    }

    // ========== 清空全部本地数据 ==========
    fun clearAllLocalData() {
        val db = writableDatabase
        db.delete("favorites", null, null)
        db.delete("history", null, null)
        db.delete("comments", null, null)
        db.delete("downloads", null, null)
        db.delete("feedback", null, null)
        db.delete("news", null, null)
        db.delete("profile", null, null)
        db.delete("settings", null, null)
    }

    // ========== 收藏 ==========
    fun isFavorite(title: String): Boolean {
        val cursor = readableDatabase.rawQuery("SELECT 1 FROM favorites WHERE title = ? LIMIT 1", arrayOf(title))
        val exists = cursor.moveToFirst()
        cursor.close()
        return exists
    }

    /** 返回 true 表示这次是「加收藏」，false 表示「取消收藏」 */
    fun toggleFavorite(article: SoftwareArticle): Boolean {
        val db = writableDatabase
        if (isFavorite(article.title)) {
            db.delete("favorites", "title = ?", arrayOf(article.title))
            return false
        }
        val values = ContentValues().apply {
            put("title", article.title)
            put("article_id", article.id)
            put("category", article.category)
            put("date", article.date)
            put("cover", article.cover)
            put("html", article.htmlContent)
            put("saved_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        return true
    }

    fun getFavorites(): List<SoftwareArticle> {
        val cursor = readableDatabase.rawQuery(
            "SELECT article_id, title, category, date, cover, html FROM favorites ORDER BY saved_at DESC", null
        )
        val list = mutableListOf<SoftwareArticle>()
        while (cursor.moveToNext()) {
            list.add(SoftwareArticle(
                id = cursor.getInt(0),
                title = cursor.getString(1) ?: "",
                category = cursor.getString(2) ?: "资讯",
                date = cursor.getString(3) ?: "",
                excerpt = "",
                coverSeed = "fav",
                cover = cursor.getString(4) ?: "",
                htmlContent = cursor.getString(5) ?: ""
            ))
        }
        cursor.close()
        return list
    }

    fun removeFavorite(title: String) {
        writableDatabase.delete("favorites", "title = ?", arrayOf(title))
    }

    fun clearFavorites() {
        writableDatabase.delete("favorites", null, null)
    }

    fun countFavorites(): Int = count("favorites")

    // ========== 浏览历史 ==========
    /** 进一次详情记一条，同一篇文章只保留最新一条 */
    fun recordHistory(article: SoftwareArticle) {
        val values = ContentValues().apply {
            put("title", article.title)
            put("article_id", article.id)
            put("category", article.category)
            put("date", article.date)
            put("cover", article.cover)
            put("html", article.htmlContent)
            put("viewed_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("history", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        // 只保留最近 200 条
        writableDatabase.execSQL(
            "DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY viewed_at DESC LIMIT 200)"
        )
    }

    fun getHistory(): List<SoftwareArticle> {
        val cursor = readableDatabase.rawQuery(
            "SELECT article_id, title, category, date, cover, html FROM history ORDER BY viewed_at DESC", null
        )
        val list = mutableListOf<SoftwareArticle>()
        while (cursor.moveToNext()) {
            list.add(SoftwareArticle(
                id = cursor.getInt(0),
                title = cursor.getString(1) ?: "",
                category = cursor.getString(2) ?: "资讯",
                date = cursor.getString(3) ?: "",
                excerpt = "",
                coverSeed = "his",
                cover = cursor.getString(4) ?: "",
                htmlContent = cursor.getString(5) ?: ""
            ))
        }
        cursor.close()
        return list
    }

    fun clearHistory() {
        writableDatabase.delete("history", null, null)
    }

    fun countHistory(): Int = count("history")

    fun deleteHistory(title: String) {
        writableDatabase.delete("history", "title = ?", arrayOf(title))
    }

    // ========== 反馈 ==========
    fun addFeedback(content: String, contact: String): Long {
        val values = ContentValues().apply {
            put("content", content)
            put("contact", contact)
            put("created_at", System.currentTimeMillis())
            put("synced", 0)
        }
        return writableDatabase.insert("feedback", null, values)
    }

    fun getUnsyncedFeedback(): List<Triple<Long, String, String>> {
        val cursor = readableDatabase.rawQuery(
            "SELECT id, content, contact FROM feedback WHERE synced = 0 ORDER BY created_at ASC", null
        )
        val list = mutableListOf<Triple<Long, String, String>>()
        while (cursor.moveToNext()) {
            list.add(Triple(
                cursor.getLong(0),
                (cursor.getString(1) ?: "").ifBlank { "" },
                cursor.getString(2) ?: ""
            ).let { Triple(it.first, it.second, it.third) })
        }
        cursor.close()
        return list
    }

    fun markFeedbackSynced(id: Long) {
        val values = ContentValues().apply { put("synced", 1) }
        writableDatabase.update("feedback", values, "id = ?", arrayOf(id.toString()))
    }

    fun countFeedback(): Int = count("feedback")

    private fun count(table: String): Int {
        val cursor = readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null)
        val n = if (cursor.moveToFirst()) cursor.getInt(0) else 0
        cursor.close()
        return n
    }

    // ========== 新闻 ==========
    fun addNews(title: String, content: String, source: String, imageUrl: String, category: String) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("title", title)
            put("content", content)
            put("source", source)
            put("image_url", imageUrl)
            put("category", category)
            put("created_at", System.currentTimeMillis())
        }
        db.insert("news", null, values)
    }

    // ========== 设置 ==========
    fun setSetting(key: String, value: String) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        db.insertWithOnConflict("settings", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getSetting(key: String, default: String = ""): String {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT value FROM settings WHERE key = ?", arrayOf(key))
        return if (cursor.moveToFirst()) {
            cursor.getString(0)
        } else {
            default
        }.also { cursor.close() }
    }
}

