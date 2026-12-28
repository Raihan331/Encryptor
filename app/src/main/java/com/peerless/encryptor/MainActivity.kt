package com.peerless.encryptor

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.textfield.TextInputEditText
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class MainActivity : AppCompatActivity() {

    private lateinit var tvSelectedFile: TextView
    private lateinit var etPassword: TextInputEditText
    private lateinit var progressBar: ProgressBar
    private lateinit var tvStatus: TextView
    private lateinit var switchNightMode: SwitchCompat

    private var selectedUri: Uri? = null
    private var selectedFileName: String = "file"
    private var isEncryptMode: Boolean = true

    // ফাইল সিলেক্ট করার লঞ্চার
    private val pickFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            selectedFileName = getFileName(this, uri) ?: "unknown_file"
            tvSelectedFile.text = "সিলেক্টেড ফাইল: $selectedFileName"
            tvStatus.text = ""
        }
    }

    // আউটপুট ফাইল সেভ করার লঞ্চার
    private val createFileLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { outputUri ->
        if (outputUri != null && selectedUri != null) {
            val password = etPassword.text.toString().trim()
            processFile(selectedUri!!, outputUri, password, isEncryptMode)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvSelectedFile = findViewById(R.id.tvSelectedFile)
        etPassword = findViewById(R.id.etPassword)
        progressBar = findViewById(R.id.progressBar)
        tvStatus = findViewById(R.id.tvStatus)
        switchNightMode = findViewById(R.id.switchNightMode)

        val tvVersion: TextView = findViewById(R.id.tvVersion)
        val versionName = packageManager.getPackageInfo(packageName, 0).versionName
        tvVersion.text = "Build by PEERLESS • v$versionName"

        val prefs = getSharedPreferences("peerless_prefs", MODE_PRIVATE)
        val isDark = prefs.getBoolean("dark_mode", false)
        switchNightMode.isChecked = isDark
        AppCompatDelegate.setDefaultNightMode(
            if (isDark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        )

        switchNightMode.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("dark_mode", isChecked).apply()
            AppCompatDelegate.setDefaultNightMode(
                if (isChecked) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
            )
        }

        findViewById<Button>(R.id.btnSelectFile).setOnClickListener {
            pickFileLauncher.launch(arrayOf("*/*"))
        }

        findViewById<Button>(R.id.btnEncrypt).setOnClickListener {
            if (!validateInput()) return@setOnClickListener
            isEncryptMode = true
            createFileLauncher.launch("${selectedFileName}.enc")
        }

        findViewById<Button>(R.id.btnDecrypt).setOnClickListener {
            if (!validateInput()) return@setOnClickListener
            isEncryptMode = false
            val outName = if (selectedFileName.endsWith(".enc")) {
                selectedFileName.removeSuffix(".enc")
            } else {
                "decrypted_$selectedFileName"
            }
            createFileLauncher.launch(outName)
        }
    }

    private fun validateInput(): Boolean {
        if (selectedUri == null) {
            Toast.makeText(this, "আগে একটি ফাইল সিলেক্ট করুন", Toast.LENGTH_SHORT).show()
            return false
        }
        if (etPassword.text.toString().trim().isEmpty()) {
            Toast.makeText(this, "একটি পাসওয়ার্ড দিন", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun generateKeyAndIv(password: String): Pair<SecretKeySpec, IvParameterSpec> {
        val digest = MessageDigest.getInstance("SHA-256")
        val keyBytes = digest.digest(password.toByteArray(Charsets.UTF_8))
        val ivBytes = keyBytes.copyOfRange(0, 16)
        return Pair(SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
    }

    private fun processFile(inputUri: Uri, outputUri: Uri, password: String, encrypt: Boolean) {
        progressBar.visibility = View.VISIBLE
        tvStatus.text = if (encrypt) "এনক্রিপ্ট হচ্ছে..." else "ডিক্রিপ্ট হচ্ছে..."

        Thread {
            try {
                val (keySpec, ivSpec) = generateKeyAndIv(password)
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, keySpec, ivSpec)

                val inputStream: InputStream = contentResolver.openInputStream(inputUri)!!
                val outputStream: OutputStream = contentResolver.openOutputStream(outputUri)!!

                val buffer = ByteArray(8192)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    val output = cipher.update(buffer, 0, bytesRead)
                    if (output != null) outputStream.write(output)
                }
                val finalBytes = cipher.doFinal()
                if (finalBytes != null) outputStream.write(finalBytes)

                inputStream.close()
                outputStream.close()

                runOnUiThread {
                    progressBar.visibility = View.GONE
                    tvStatus.text = if (encrypt) {
                        "সফলভাবে এনক্রিপ্ট ও সেভ হয়েছে!"
                    } else {
                        "সফলভাবে ডিক্রিপ্ট ও সেভ হয়েছে!"
                    }
                    Toast.makeText(this, tvStatus.text, Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progressBar.visibility = View.GONE
                    tvStatus.text = if (encrypt) {
                        "ব্যর্থ হয়েছে: ${e.localizedMessage}"
                    } else {
                        "ভুল পাসওয়ার্ড অথবা ফাইলটি এনক্রিপ্টেড নয়!"
                    }
                }
            }
        }.start()
    }

    private fun getFileName(context: Context, uri: Uri): String? {
        var name: String? = null
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index != -1) name = it.getString(index)
            }
        }
        return name
    }
}
