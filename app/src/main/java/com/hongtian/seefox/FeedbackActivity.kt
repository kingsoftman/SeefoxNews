package com.hongtian.seefox

import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class FeedbackActivity : AppCompatActivity() {

    private lateinit var input: EditText
    private lateinit var contact: EditText
    private lateinit var submit: TextView
    private var sending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_feedback)
        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }
        input = findViewById(R.id.feedbackInput)
        contact = findViewById(R.id.contactInput)
        submit = findViewById(R.id.submitBtn)
        submit.setOnClickListener { doSubmit() }
        retryPending()
    }

    private fun doSubmit() {
        if (sending) return
        val content = input.text.toString().trim()
        if (content.length < 5) {
            Toast.makeText(this, "多写几个字吧，至少 5 个字", Toast.LENGTH_SHORT).show()
            return
        }
        val contactText = contact.text.toString().trim()
        val db = DBHelper.getInstance(this)
        val id = db.addFeedback(content, contactText)
        sending = true
        submit.text = "提交中…"
        submit.isEnabled = false

        ApiClient.submitFeedback(this, content, contactText) { ok ->
            sending = false
            submit.text = "提交反馈"
            submit.isEnabled = true
            if (ok) {
                db.markFeedbackSynced(id)
                input.setText("")
                contact.setText("")
                Toast.makeText(this, "已提交，谢谢你", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                Toast.makeText(this, "网络不通，已存在本地，联网后会自动补发", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    /** 把之前没发出去的反馈补一遍 */
    private fun retryPending() {
        val db = DBHelper.getInstance(this)
        val pending = db.getUnsyncedFeedback()
        if (pending.isEmpty()) return
        // 只补发最近 5 条，避免一次打开页面打太多请求
        pending.takeLast(5).forEach { (id, content, contactText) ->
            ApiClient.submitFeedback(this, content, contactText) { ok ->
                if (ok) db.markFeedbackSynced(id)
            }
        }
    }
}
