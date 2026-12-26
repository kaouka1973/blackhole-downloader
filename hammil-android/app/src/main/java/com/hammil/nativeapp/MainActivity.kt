package com.hammil.nativeapp

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.Editable
import android.text.TextWatcher
import android.util.Patterns
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.hammil.nativeapp.databinding.ActivityMainBinding
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private var currentUrl: String = ""
    private var currentInfo: VideoInfo? = null
    private var isAudioMode: Boolean = false
    private var selectedQuality: String = "720p"
    private var isDownloading: Boolean = false
    private var activeProcessId: String? = null

    private val videoQualities = mutableListOf("1080p", "720p", "480p", "360p")
    private val audioQualities = listOf("320", "192", "128")

    private val historyPrefs by lazy { getSharedPreferences("hammil_history", Context.MODE_PRIVATE) }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val denied = grants.entries.any { !it.value }
        if (denied) {
            showError("يرجى السماح بصلاحية التخزين لحفظ الفيديوهات في مجلد التنزيلات.")
        } else {
            startDownload()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupUi()
        initEngineInBackground()
        renderHistory()
        handleIncomingShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val matcher = Patterns.WEB_URL.matcher(sharedText)
            if (matcher.find()) {
                val extractedUrl = matcher.group()
                binding.etUrl.setText(extractedUrl)
                showToast("تم استلام الرابط من المشاركة")
            }
        }
    }

    private fun setupUi() {
        binding.etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                binding.btnClear.visibility = if (s.isNullOrBlank()) View.GONE else View.VISIBLE
                binding.tvError.visibility = View.GONE
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.etUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                fetchInfo()
                true
            } else {
                false
            }
        }

        binding.btnPaste.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clipText = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
            if (clipText.isBlank()) {
                showToast("الحافظة فارغة حالياً")
            } else {
                val matcher = Patterns.WEB_URL.matcher(clipText)
                val finalUrl = if (matcher.find()) matcher.group() else clipText
                binding.etUrl.setText(finalUrl)
                showToast("تم لصق الرابط")
            }
        }

        binding.btnClear.setOnClickListener {
            binding.etUrl.setText("")
            binding.cardPreview.visibility = View.GONE
            binding.tvError.visibility = View.GONE
            currentInfo = null
        }

        binding.btnFetchInfo.setOnClickListener { fetchInfo() }

        binding.btnUpdateYtdlp.setOnClickListener { updateYtDlp() }

        binding.toggleMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            isAudioMode = (checkedId == R.id.btnModeAudio)
            renderQualityChoices()
            updateDownloadButtonText()
        }

        binding.btnDownload.setOnClickListener {
            if (!ensureStoragePermissionAndDownload()) return@setOnClickListener
            startDownload()
        }

        binding.btnCancel.setOnClickListener {
            activeProcessId?.let { id ->
                YoutubeDL.getInstance().destroyProcessById(id)
                showToast("تم إلغاء التحميل")
            }
        }

        binding.btnClearHistory.setOnClickListener {
            historyPrefs.edit().remove("items").apply()
            renderHistory()
            showToast("تم مسح سجل التحميلات")
        }
    }

    private fun initEngineInBackground() {
        binding.tvEngineStatus.text = "جاري تهيئة المحرك..."
        binding.btnFetchInfo.isEnabled = false
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    HammilApp.initEngine(application)
                }
                binding.tvEngineStatus.text = "المحرك جاهز (بدون سيرفر)"
                binding.btnFetchInfo.isEnabled = true
            } catch (e: Exception) {
                binding.tvEngineStatus.text = "خطأ في التهيئة"
                showError("تعذّر تهيئة محرك التحميل داخل الهاتف: ${e.localizedMessage ?: "خطأ غير معروف"}")
            }
        }
    }

    private fun updateYtDlp() {
        binding.btnUpdateYtdlp.isEnabled = false
        binding.btnUpdateYtdlp.text = "جاري التحديث..."
        lifecycleScope.launch {
            try {
                val status = withContext(Dispatchers.IO) {
                    if (!HammilApp.isEngineReady) HammilApp.initEngine(application)
                    YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
                }
                showToast(
                    if (status == YoutubeDL.UpdateStatus.DONE) "تم تحديث yt-dlp بنجاح"
                    else "yt-dlp محدّث بالفعل لأحدث إصدار"
                )
            } catch (e: Exception) {
                showError("تعذّر تحديث yt-dlp. تحقق من الاتصال بالإنترنت.")
            } finally {
                binding.btnUpdateYtdlp.isEnabled = true
                binding.btnUpdateYtdlp.text = "تحديث yt-dlp"
            }
        }
    }

    private fun fetchInfo() {
        val url = binding.etUrl.text?.toString()?.trim().orEmpty()
        if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            showError("يرجى إدخال رابط صالح يبدأ بـ https:// أو http://")
            return
        }

        if (!HammilApp.isEngineReady) {
            showError("المحرك لا يزال قيد التهيئة، انتظر لحظة وحاول مجدداً.")
            return
        }

        currentUrl = url
        binding.tvError.visibility = View.GONE
        binding.cardPreview.visibility = View.GONE
        binding.btnFetchInfo.isEnabled = false
        binding.btnFetchInfo.text = "جاري جلب التفاصيل..."

        lifecycleScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().getInfo(url)
                }
                currentInfo = info
                populatePreview(info, url)
            } catch (e: Exception) {
                showError(translateError(e))
            } finally {
                binding.btnFetchInfo.isEnabled = true
                binding.btnFetchInfo.text = "جلب التفاصيل"
            }
        }
    }

    private fun populatePreview(info: VideoInfo, url: String) {
        binding.tvTitle.text = info.title ?: "بدون عنوان"
        binding.tvPlatform.text = detectPlatform(url)
        binding.tvDuration.text = formatDuration(info.duration)

        // استخراج الجودات المتاحة من صيغ الفيديو
        val heights = info.formats
            ?.mapNotNull { fmt -> if (fmt.height >= 144 && fmt.vcodec != "none") fmt.height else null }
            ?.distinct()
            ?.sortedDescending()
            .orEmpty()

        videoQualities.clear()
        if (heights.isNotEmpty()) {
            heights.take(5).forEach { h -> videoQualities.add("${h}p") }
        } else {
            videoQualities.add("best")
        }

        binding.cardPreview.visibility = View.VISIBLE
        renderQualityChoices()
        updateDownloadButtonText()

        val thumbUrl = info.thumbnail
        if (!thumbUrl.isNullOrBlank()) {
            lifecycleScope.launch {
                val bmp = withContext(Dispatchers.IO) { loadBitmap(thumbUrl) }
                if (bmp != null) {
                    binding.ivThumbnail.setImageBitmap(bmp)
                }
            }
        } else {
            binding.ivThumbnail.setImageDrawable(null)
        }
    }

    private fun renderQualityChoices() {
        binding.rgQualities.removeAllViews()
        val choices = if (isAudioMode) audioQualities else videoQualities
        binding.tvQualityLabel.text = if (isAudioMode) "اختر جودة الصوت (MP3):" else "اختر جودة الفيديو (MP4):"

        val defaultChoice = if (isAudioMode) {
            "192"
        } else {
            choices.firstOrNull { it == "720p" } ?: choices.firstOrNull() ?: "best"
        }
        selectedQuality = defaultChoice

        choices.forEach { q ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = when {
                    isAudioMode -> "${q}kbps"
                    q == "best" -> "الأفضل"
                    else -> q
                }
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                textSize = 12f
                isChecked = (q == defaultChoice)
                setPadding(8, 4, 16, 4)
                setOnClickListener {
                    selectedQuality = q
                    updateDownloadButtonText()
                }
            }
            binding.rgQualities.addView(rb)
        }
    }

    private fun updateDownloadButtonText() {
        val label = if (isAudioMode) {
            "تحميل الآن (MP3 • ${selectedQuality}kbps)"
        } else if (selectedQuality == "best") {
            "تحميل الآن (MP4 • أفضل جودة)"
        } else {
            "تحميل الآن (MP4 • $selectedQuality)"
        }
        binding.btnDownload.text = label
    }

    private fun ensureStoragePermissionAndDownload(): Boolean {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                storagePermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    )
                )
                return false
            }
        }
        return true
    }

    private fun startDownload() {
        if (isDownloading || currentUrl.isBlank()) return
        val info = currentInfo ?: return

        isDownloading = true
        binding.tvError.visibility = View.GONE
        binding.layoutProgress.visibility = View.VISIBLE
        binding.progressBar.isIndeterminate = true
        binding.tvProgressStatus.text = if (isAudioMode) "جاري التحضير والتحويل إلى MP3..." else "جاري تجهيز الفيديو..."
        binding.btnDownload.isEnabled = false

        val processId = "hammil_${UUID.randomUUID().toString().take(8)}"
        activeProcessId = processId

        val downloadDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Hammil"
        )
        if (!downloadDir.exists()) downloadDir.mkdirs()

        val request = YoutubeDLRequest(currentUrl).apply {
            addOption("-o", File(downloadDir, "%(title).90s.%(ext)s").absolutePath)
            addOption("--no-playlist")
            if (isAudioMode) {
                addOption("-x")
                addOption("--audio-format", "mp3")
                addOption("--audio-quality", "${selectedQuality}K")
                addOption("--embed-metadata")
            } else {
                val height = selectedQuality.removeSuffix("p").toIntOrNull()
                if (height != null) {
                    addOption(
                        "-f",
                        "bestvideo[height<=$height][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=$height]+bestaudio/best[height<=$height]/best"
                    )
                } else {
                    addOption("-f", "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best")
                }
                addOption("--merge-output-format", "mp4")
            }
        }

        lifecycleScope.launch {
            try {
                val beforeFiles = downloadDir.listFiles()?.map { it.name }?.toSet().orEmpty()
                withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                        runOnUiThread {
                            if (progress >= 0f) {
                                binding.progressBar.isIndeterminate = false
                                binding.progressBar.progress = progress.toInt().coerceIn(0, 100)
                                val etaText = if (etaInSeconds > 0) " • متبقي ${etaInSeconds}ث" else ""
                                binding.tvProgressStatus.text = "جاري التحميل ${progress.toInt()}%$etaText"
                            } else if (line.isNotBlank()) {
                                binding.tvProgressStatus.text = if (isAudioMode) "جاري التحويل إلى MP3..." else "جاري دمج الفيديو والصوت..."
                            }
                        }
                    }
                }

                // فحص الملفات الجديدة ليظهر الفيديو/MP3 فوراً في المعرض ومدير الملفات
                val newFiles = downloadDir.listFiles()
                    ?.filter { it.isFile && it.name !in beforeFiles }
                    ?.map { it.absolutePath }
                    .orEmpty()
                if (newFiles.isNotEmpty()) {
                    MediaScannerConnection.scanFile(
                        this@MainActivity,
                        newFiles.toTypedArray(),
                        null,
                        null
                    )
                }

                saveHistoryItem(
                    title = info.title ?: "ملف محمّل",
                    url = currentUrl,
                    platform = detectPlatform(currentUrl),
                    label = if (isAudioMode) "MP3 ${selectedQuality}kbps" else "MP4 $selectedQuality"
                )
                renderHistory()
                showToast("تم الحفظ بنجاح في Download/Hammil")
            } catch (e: Exception) {
                val msg = e.message?.lowercase().orEmpty()
                if (!msg.contains("cancelled") && !msg.contains("destroyed")) {
                    showError(translateError(e))
                }
            } finally {
                isDownloading = false
                activeProcessId = null
                binding.layoutProgress.visibility = View.GONE
                binding.btnDownload.isEnabled = true
            }
        }
    }

    private fun saveHistoryItem(title: String, url: String, platform: String, label: String) {
        val raw = historyPrefs.getString("items", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        val newArr = JSONArray()
        newArr.put(JSONObject().apply {
            put("title", title)
            put("url", url)
            put("platform", platform)
            put("label", label)
        })
        for (i in 0 until minOf(arr.length(), 19)) {
            val item = arr.optJSONObject(i) ?: continue
            if (item.optString("url") != url || item.optString("label") != label) {
                newArr.put(item)
            }
        }
        historyPrefs.edit().putString("items", newArr.toString()).apply()
    }

    private fun renderHistory() {
        binding.layoutHistoryItems.removeAllViews()
        val raw = historyPrefs.getString("items", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        if (arr.length() == 0) {
            binding.tvHistoryEmpty.visibility = View.VISIBLE
            binding.btnClearHistory.visibility = View.GONE
            return
        }
        binding.tvHistoryEmpty.visibility = View.GONE
        binding.btnClearHistory.visibility = View.VISIBLE

        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_input)
                setPadding(28, 22, 28, 22)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 14 }
                setOnClickListener {
                    binding.etUrl.setText(item.optString("url"))
                    fetchInfo()
                }
            }
            val tvTitle = TextView(this).apply {
                text = item.optString("title")
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                textSize = 13f
                maxLines = 1
            }
            val tvMeta = TextView(this).apply {
                text = "${item.optString("platform")} • ${item.optString("label")}"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.cyan))
                textSize = 11f
            }
            row.addView(tvTitle)
            row.addView(tvMeta)
            binding.layoutHistoryItems.addView(row)
        }
    }

    private fun translateError(exc: Exception): String {
        val raw = (exc.message ?: "").lowercase()
        return when {
            raw.contains("private") || raw.contains("sign in") || raw.contains("login") ->
                "هذا المحتوى خاص أو يتطلب تسجيل الدخول."
            raw.contains("unavailable") || raw.contains("removed") || raw.contains("404") ->
                "الفيديو غير متاح أو تم حذفه."
            raw.contains("unsupported url") || raw.contains("no suitable extractor") ->
                "الرابط غير مدعوم. جرّب YouTube أو TikTok أو Instagram أو Facebook أو X."
            raw.contains("permission") || raw.contains("eacces") ->
                "لا توجد صلاحية للكتابة في مجلد التنزيلات. فعّل صلاحية التخزين من إعدادات التطبيق."
            raw.contains("network") || raw.contains("timeout") || raw.contains("unable to resolve") ->
                "تعذّر الاتصال بالإنترنت. تحقق من الشبكة وحاول مجدداً."
            else -> "حدث خطأ أثناء المعالجة: ${exc.message?.take(120) ?: "حاول مرة أخرى"}"
        }
    }

    private fun detectPlatform(url: String): String {
        val lower = url.lowercase()
        return when {
            "youtube.com" in lower || "youtu.be" in lower -> "YouTube"
            "tiktok.com" in lower -> "TikTok"
            "instagram.com" in lower || "instagr.am" in lower -> "Instagram"
            "facebook.com" in lower || "fb.watch" in lower -> "Facebook"
            "x.com" in lower || "twitter.com" in lower -> "X"
            else -> "رابط مباشر"
        }
    }

    private fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%02d:%02d", m, s)
    }

    private fun loadBitmap(urlStr: String) = try {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.doInput = true
        conn.connect()
        conn.inputStream.use { BitmapFactory.decodeStream(it) }
    } catch (_: Exception) {
        null
    }

    private fun showError(message: String) {
        binding.tvError.text = message
        binding.tvError.visibility = View.VISIBLE
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
