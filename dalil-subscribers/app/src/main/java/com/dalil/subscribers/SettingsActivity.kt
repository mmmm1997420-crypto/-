package com.dalil.subscribers

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val editor = findViewById<EditText>(R.id.jsonEditor)
        editor.setText(Config.rawJson(this))

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            val err = Config.save(this, editor.text.toString())
            if (err == null) {
                Toast.makeText(this, "تم الحفظ", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                Toast.makeText(this, err, Toast.LENGTH_LONG).show()
            }
        }
        findViewById<Button>(R.id.btnCancel).setOnClickListener { finish() }
    }
}
