package com.epdf.reader

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentContainerView
import androidx.pdf.viewer.fragment.PdfViewerFragment
import java.io.File

class JetpackPdfActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FILE_PATH = "extra_file_path"
        const val EXTRA_FILE_NAME = "extra_file_name"
        private const val PDF_CONTAINER_ID = 0x10203040
        private const val PDF_FRAGMENT_TAG = "jetpack_pdf_viewer_fragment"
    }

    private var pdfFragment: PdfViewerFragment? = null
    private var currentFilePath: String? = null
    private var titleView: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.parseColor("#1A1D24")

        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1A1D24"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1A1D24"))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val backBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_revert)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = "Geri"
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { finish() }
        }

        val title = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView = title

        val searchBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_search)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = "PDF içinde ara"
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener {
                val frag = pdfFragment ?: (supportFragmentManager.findFragmentByTag(PDF_FRAGMENT_TAG) as? PdfViewerFragment)
                if (frag != null) {
                    frag.isTextSearchActive = !frag.isTextSearchActive
                }
            }
        }

        val shareBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_share)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = "Paylaş"
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { shareCurrentPdf() }
        }

        topBar.addView(backBtn)
        topBar.addView(title)
        topBar.addView(searchBtn)
        topBar.addView(shareBtn)

        val container = FragmentContainerView(this).apply {
            id = PDF_CONTAINER_ID
            setBackgroundColor(Color.parseColor("#ECEFF4"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        root.addView(topBar)
        root.addView(container)
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(topBar) { view, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            view.setPadding(dp(8), sysBars.top + dp(8), dp(8), dp(8))
            insets
        }

        val existing = supportFragmentManager.findFragmentByTag(PDF_FRAGMENT_TAG) as? PdfViewerFragment
        if (existing != null) {
            pdfFragment = existing
        } else {
            val frag = PdfViewerFragment()
            supportFragmentManager.beginTransaction()
                .replace(PDF_CONTAINER_ID, frag, PDF_FRAGMENT_TAG)
                .commitNow()
            pdfFragment = frag
        }

        openFromIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFromIntent(intent)
    }

    private fun openFromIntent(intent: Intent?) {
        val filePath = intent?.getStringExtra(EXTRA_FILE_PATH) ?: return
        val fileName = intent.getStringExtra(EXTRA_FILE_NAME) ?: File(filePath).name
        currentFilePath = filePath
        titleView?.text = fileName

        val file = File(filePath)
        if (!file.exists()) {
            Toast.makeText(this, "PDF dosyası bulunamadı", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        runCatching {
            val contentUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            pdfFragment?.documentUri = contentUri
        }.onFailure { err ->
            Toast.makeText(this, "PDF açılamadı: ${err.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareCurrentPdf() {
        val path = currentFilePath ?: return
        runCatching {
            val file = File(path)
            val contentUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "PDF Paylaş"))
        }
    }
}
