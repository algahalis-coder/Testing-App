package com.example.tpmtester

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * TPM Tester: aplikasi luar untuk menguji APC (Kebijakan Koneksi Aplikasi) Task Process Manager.
 * - Mengirim teks / tautan / file ke Mini Aplikasi (lewat menu Bagikan atau langsung).
 * - Menerima kiriman dari Mini Aplikasi (TPM.send) dan mencatat siapa yang membuka (TPM.openApp).
 * Tidak punya izin khusus dan tidak memakai Shizuku/ADB.
 */
class MainActivity : Activity() {
    private val tpmPkg = "com.algahalis.taskprocessmanager"
    private val tpmShare = "com.example.taskprocessmanager.ApcShareActivity"
    private val reqPick = 41

    private lateinit var textIn: EditText
    private lateinit var linkIn: EditText
    private lateinit var picked: TextView
    private lateinit var viaChooser: Switch
    private lateinit var logView: TextView
    private var pickedUri: Uri? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun title(t: String) = TextView(this).apply {
        text = t
        textSize = 16f
        setPadding(0, dp(16), 0, dp(4))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        col.addView(TextView(this).apply { text = "TPM Tester"; textSize = 22f })
        col.addView(
            TextView(this).apply {
                text = "Menguji APC Task Process Manager. Pasangkan dulu lewat TaskCode, lalu kirim dari sini ke Mini Aplikasi, atau kirim dari HTML ke sini."
                textSize = 13f
            },
        )

        viaChooser = Switch(this).apply { text = "Pakai menu Bagikan (bukan langsung)"; isChecked = false }
        col.addView(viaChooser)

        col.addView(title("Teks"))
        textIn = EditText(this).apply { setText("Halo dari TPM Tester"); setSingleLine(false) }
        col.addView(textIn)
        col.addView(Button(this).apply { text = "Kirim teks"; setOnClickListener { sendText(textIn.text.toString(), "teks") } })

        col.addView(title("Tautan"))
        linkIn = EditText(this).apply { setText("https://example.com"); setSingleLine() }
        col.addView(linkIn)
        col.addView(Button(this).apply { text = "Kirim tautan"; setOnClickListener { sendText(linkIn.text.toString(), "tautan") } })

        col.addView(title("File"))
        picked = TextView(this).apply { text = "Belum ada file dipilih" }
        col.addView(picked)
        col.addView(Button(this).apply { text = "Pilih file…"; setOnClickListener { pick() } })
        col.addView(Button(this).apply { text = "Kirim file"; setOnClickListener { sendFile() } })

        col.addView(title("Catatan (kirim / terima)"))
        logView = TextView(this).apply { textSize = 12f; setTextIsSelectable(true) }
        col.addView(logView)
        col.addView(Button(this).apply { text = "Hapus catatan"; setOnClickListener { prefs().edit().remove("log").apply(); showLog() } })

        setContentView(ScrollView(this).apply { addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) })
        showLog()
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun prefs() = getSharedPreferences("tester", MODE_PRIVATE)

    private fun log(msg: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val lines = (prefs().getString("log", "") ?: "").split("\n").filter { it.isNotEmpty() }.takeLast(99)
        prefs().edit().putString("log", (lines + "$t  $msg").joinToString("\n")).apply()
        showLog()
    }

    private fun showLog() {
        val lines = (prefs().getString("log", "") ?: "").split("\n").filter { it.isNotEmpty() }
        logView.text = if (lines.isEmpty()) "(kosong)" else lines.reversed().joinToString("\n\n")
    }

    // ---------- menerima ----------

    @Suppress("DEPRECATION")
    private fun handle(i: Intent?) {
        i ?: return
        val from = referrer?.takeIf { it.scheme == "android-app" }?.host
        if (i.action == Intent.ACTION_SEND) {
            val uri: Uri? = i.getParcelableExtra(Intent.EXTRA_STREAM)
            if (uri != null) {
                val (name, size) = nameSize(uri)
                val head = try {
                    contentResolver.openInputStream(uri)?.use { s ->
                        val b = ByteArray(48)
                        val n = s.read(b)
                        if (n > 0) String(b, 0, n).filter { it.isLetterOrDigit() || it in " .,:;-_/" } else ""
                    }.orEmpty()
                } catch (e: Exception) {
                    "tidak terbaca: ${e.message}"
                }
                log("DITERIMA file \"$name\" ($size byte) dari ${from ?: "tidak diketahui"} · awal isi: $head")
            } else {
                val t = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
                log("DITERIMA teks/tautan dari ${from ?: "tidak diketahui"}: ${t.take(300)}")
            }
        } else if (i.action == Intent.ACTION_MAIN && from != null && from != packageName) {
            log("DIBUKA oleh $from (mis. TPM.openApp)")
        }
    }

    private fun nameSize(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment ?: "file"
        var size = -1L
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = c.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0) name = c.getString(n)
                    if (s >= 0) size = c.getLong(s)
                }
            }
        } catch (e: Exception) {
            // abaikan
        }
        return name to size
    }

    // ---------- mengirim ----------

    private fun pick() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), reqPick)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqPick && resultCode == RESULT_OK) {
            pickedUri = data?.data
            picked.text = pickedUri?.let { nameSize(it).first } ?: "Belum ada file dipilih"
        }
    }

    private fun sendText(text: String, label: String) {
        if (text.isBlank()) { log("Kosong, tidak dikirim"); return }
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        launch(i, label)
    }

    private fun sendFile() {
        val u = pickedUri ?: run { log("Pilih file dulu"); return }
        val i = Intent(Intent.ACTION_SEND)
            .setType(contentResolver.getType(u) ?: "*/*")
            .putExtra(Intent.EXTRA_STREAM, u)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri("", u)
        launch(i, "file ${nameSize(u).first}")
    }

    private fun launch(i: Intent, label: String) {
        try {
            if (viaChooser.isChecked) {
                val ch = Intent.createChooser(i, "Kirim ke Mini Aplikasi").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(ch)
                log("Membuka menu Bagikan untuk $label")
            } else {
                i.setClassName(tpmPkg, tpmShare)
                startActivity(i)
                log("Dikirim langsung ke TPM: $label (hasil: lihat layar TPM / Mini Aplikasi)")
            }
        } catch (e: Exception) {
            log("GAGAL mengirim $label: ${e.message}")
        }
    }
}
