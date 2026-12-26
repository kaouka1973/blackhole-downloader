package com.hammil.nativeapp

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.Editable
import android.text.TextWatcher
import android.util.Patterns
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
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
    private var selectedFormat: String = "mp4"
    private var selectedQuality: String = "720p"
    private var isDownloading: Boolean = false
    private var activeProcessId: String? = null
    private var lastDownloadedFile: File? = null
    private var pendingAutoFetchUrl: String? = null

    private val videoQualities = mutableListOf("1080p", "720p", "480p", "360p")
    private val audioQualities = listOf("320", "192", "128")

    private val historyPrefs by lazy { getSharedPreferences("hammil_history", Context.MODE_PRIVATE) }
    private val metaPrefs by lazy { getSharedPreferences("hammil_meta", Context.MODE_PRIVATE) }
    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    private val downloadDir: File
        get() = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Hammil"
        )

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

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* الاختياري: نستمر بالتحميل حتى لو لم يمنح المستخدم صلاحية الإشعارات */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Hammil)
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        createNotificationChannel()
        requestNotificationPermissionIfNeeded()
        setupUi()
        initEngineInBackground()
        renderDownloadedFiles()
        renderHistory()
        handleIncomingShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        renderDownloadedFiles()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "تحميلات حمّل",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "إشعارات تقدّم التحميل في تطبيق حمّل"
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val matcher = Patterns.WEB_URL.matcher(sharedText)
            if (matcher.find()) {
                val extractedUrl = matcher.group()
                binding.etUrl.setText(extractedUrl)
                updatePlatformStyling(extractedUrl)
                if (HammilApp.isEngineReady) {
                    fetchInfo()
                } else {
                    pendingAutoFetchUrl = extractedUrl
                    showToast("تم استلام الرابط — سيتم جلب التفاصيل تلقائياً")
                }
            }
        }
    }

    private fun setupUi() {
        binding.etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val value = s?.toString().orEmpty()
                binding.btnClear.visibility = if (value.isBlank()) View.GONE else View.VISIBLE
                binding.tvError.visibility = View.GONE
                updatePlatformStyling(value)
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
            binding.tvDetectedPlatform.visibility = View.GONE
            binding.etTrimStart.setText("")
            binding.etTrimEnd.setText("")
            currentInfo = null
        }

        binding.btnFetchInfo.setOnClickListener { fetchInfo() }
        binding.btnUpdateYtdlp.setOnClickListener { updateYtDlp(silent = false) }

        binding.toggleMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            isAudioMode = (checkedId == R.id.btnModeAudio)
            updateFormatButtons()
            renderQualityChoices()
            updateDownloadButtonText()
        }

        binding.toggleFormat.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            selectedFormat = if (isAudioMode) {
                if (checkedId == R.id.btnFormatSecondary) "m4a" else "mp3"
            } else {
                if (checkedId == R.id.btnFormatSecondary) "webm" else "mp4"
            }
            updateDownloadButtonText()
        }

        binding.btnDownload.setOnClickListener {
            if (!ensureStoragePermissionAndDownload()) return@setOnClickListener
            startDownload()
        }

        binding.btnCancel.setOnClickListener {
            activeProcessId?.let { id ->
                YoutubeDL.getInstance().destroyProcessById(id)
                notificationManager.cancel(NOTIFICATION_ID)
                showToast("تم إلغاء التحميل")
            }
        }

        binding.btnOpenLast.setOnClickListener {
            lastDownloadedFile?.let { openMediaFile(it) }
        }

        binding.btnShareLast.setOnClickListener {
            lastDownloadedFile?.let { shareMediaFile(it) }
        }

        binding.btnRefreshDownloads.setOnClickListener {
            renderDownloadedFiles()
            showToast("تم تحديث قائمة تحميلاتي")
        }

        binding.btnClearHistory.setOnClickListener {
            historyPrefs.edit().remove("items").apply()
            renderHistory()
            showToast("تم مسح سجل الروابط")
        }
    }

    private fun updateFormatButtons() {
        if (isAudioMode) {
            binding.btnFormatPrimary.text = "MP3"
            binding.btnFormatSecondary.text = "M4A"
            selectedFormat = "mp3"
        } else {
            binding.btnFormatPrimary.text = "MP4"
            binding.btnFormatSecondary.text = "WebM"
            selectedFormat = "mp4"
        }
        binding.toggleFormat.check(R.id.btnFormatPrimary)
    }

    private fun updatePlatformStyling(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            binding.tvDetectedPlatform.visibility = View.GONE
            return
        }
        val platform = detectPlatform(url)
        binding.tvDetectedPlatform.text = platform
        binding.tvDetectedPlatform.visibility = View.VISIBLE

        val accentColor = when (platform) {
            "YouTube" -> Color.parseColor("#EF4444")
            "TikTok" -> Color.parseColor("#22D3EE")
            "Instagram" -> Color.parseColor("#E879F9")
            "Facebook" -> Color.parseColor("#3B82F6")
            "X" -> Color.parseColor("#E2E8F0")
            else -> Color.parseColor("#A78BFA")
        }
        binding.tvDetectedPlatform.setTextColor(accentColor)
        binding.tvPlatform.setTextColor(accentColor)
        (binding.btnModeVideo as? com.google.android.material.button.MaterialButton)?.strokeColor =
            ColorStateList.valueOf(accentColor)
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

                // تشغيل جلب التفاصيل تلقائياً إذا وصل الرابط عبر المشاركة
                pendingAutoFetchUrl?.let { sharedUrl ->
                    pendingAutoFetchUrl = null
                    binding.etUrl.setText(sharedUrl)
                    fetchInfo()
                }

                // تحديث صامت لـ yt-dlp مرة كل 7 أيام
                maybeSilentAutoUpdate()
            } catch (e: Exception) {
                binding.tvEngineStatus.text = "خطأ في التهيئة"
                showError("تعذّر تهيئة محرك التحميل داخل الهاتف: ${e.localizedMessage ?: "خطأ غير معروف"}")
            }
        }
    }

    private fun maybeSilentAutoUpdate() {
        val lastCheck = metaPrefs.getLong("last_ytdlp_update", 0L)
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
        if (System.currentTimeMillis() - lastCheck > sevenDaysMs) {
            updateYtDlp(silent = true)
        }
    }

    private fun updateYtDlp(silent: Boolean) {
        if (!silent) {
            binding.btnUpdateYtdlp.isEnabled = false
            binding.btnUpdateYtdlp.text = "جاري التحديث..."
        }
        lifecycleScope.launch {
            try {
                val status = withContext(Dispatchers.IO) {
                    if (!HammilApp.isEngineReady) HammilApp.initEngine(application)
                    YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
                }
                metaPrefs.edit().putLong("last_ytdlp_update", System.currentTimeMillis()).apply()
                if (!silent) {
                    showToast(
                        if (status == YoutubeDL.UpdateStatus.DONE) "تم تحديث yt-dlp بنجاح"
                        else "yt-dlp محدّث بالفعل لأحدث إصدار"
                    )
                }
            } catch (_: Exception) {
                if (!silent) {
                    showError("تعذّر تحديث yt-dlp. تحقق من الاتصال بالإنترنت.")
                }
            } finally {
                if (!silent) {
                    binding.btnUpdateYtdlp.isEnabled = true
                    binding.btnUpdateYtdlp.text = "تحديث yt-dlp"
                }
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
                    val infoRequest = YoutubeDLRequest(url).apply {
                        addOption("--no-warnings")
                        addOption("--no-playlist")
                    }
                    YoutubeDL.getInstance().getInfo(infoRequest)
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
        binding.tvQualityLabel.text = if (isAudioMode) "اختر جودة الصوت:" else "اختر جودة الفيديو:"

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
                setPadding(8, 4, 14, 4)
                setOnClickListener {
                    selectedQuality = q
                    updateDownloadButtonText()
                }
            }
            binding.rgQualities.addView(rb)
        }
    }

    private fun updateDownloadButtonText() {
        val ext = selectedFormat.uppercase()
        val label = if (isAudioMode) {
            "تحميل الآن ($ext • ${selectedQuality}kbps)"
        } else if (selectedQuality == "best") {
            "تحميل الآن ($ext • أفضل جودة)"
        } else {
            "تحميل الآن ($ext • $selectedQuality)"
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

    private fun buildDownloadRequest(includeThumbnailEmbed: Boolean): YoutubeDLRequest {
        val isPlaylist = binding.cbPlaylist.isChecked
        val wantsSubs = binding.cbSubtitles.isChecked
        val trimStart = binding.etTrimStart.text?.toString()?.trim().orEmpty()
        val trimEnd = binding.etTrimEnd.text?.toString()?.trim().orEmpty()

        val outputTemplate = if (isPlaylist) {
            File(downloadDir, "%(playlist_title)s/%(title).85s.%(ext)s").absolutePath
        } else {
            File(downloadDir, "%(title).90s.%(ext)s").absolutePath
        }

        return YoutubeDLRequest(currentUrl).apply {
            addOption("-o", outputTemplate)
            addOption("--no-warnings")
            if (!isPlaylist) {
                addOption("--no-playlist")
            }

            if (wantsSubs) {
                addOption("--write-sub")
                addOption("--write-auto-sub")
                addOption("--sub-lang", "ar")
                addOption("--convert-subs", "srt")
            }

            if (trimStart.isNotBlank() || trimEnd.isNotBlank()) {
                val startPart = trimStart.ifBlank { "0:00" }
                val endPart = trimEnd.ifBlank { "inf" }
                addOption("--download-sections", "*$startPart-$endPart")
                addOption("--force-keyframes-at-cuts")
            }

            if (isAudioMode) {
                addOption("-x")
                addOption("--audio-format", selectedFormat)
                addOption("--audio-quality", "${selectedQuality}K")
                addOption("--embed-metadata")
                if (includeThumbnailEmbed) {
                    addOption("--embed-thumbnail")
                }
            } else {
                val height = selectedQuality.removeSuffix("p").toIntOrNull()
                val extFilter = if (selectedFormat == "webm") "webm" else "mp4"
                if (height != null) {
                    addOption(
                        "-f",
                        "bestvideo[height<=$height][ext=$extFilter]+bestaudio/bestvideo[height<=$height]+bestaudio/best[height<=$height]/best"
                    )
                } else {
                    addOption("-f", "bestvideo[ext=$extFilter]+bestaudio/best[ext=$extFilter]/best")
                }
                addOption("--merge-output-format", extFilter)
            }
        }
    }

    private fun updateProgressNotification(title: String, percent: Int, indeterminate: Boolean) {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("جاري التحميل: ${title.take(35)}")
            .setContentText(if (indeterminate) "جاري المعالجة..." else "$percent%")
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        try {
            notificationManager.notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
            // في حال رفض صلاحية الإشعارات
        }
    }

    private fun showCompletedNotification(file: File) {
        val uri = getFileUri(file)
        val openIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, getMimeType(file))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("اكتمل التحميل ✓")
            .setContentText("${file.name} — اضغط للفتح")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
        try {
            notificationManager.notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
        }
    }

    private fun startDownload() {
        if (isDownloading || currentUrl.isBlank()) return
        val info = currentInfo ?: return

        isDownloading = true
        binding.tvError.visibility = View.GONE
        binding.layoutProgress.visibility = View.VISIBLE
        binding.progressBar.isIndeterminate = true
        binding.tvProgressStatus.text = if (isAudioMode) "جاري الاستخراج والتحويل..." else "جاري تجهيز الفيديو..."
        binding.btnDownload.isEnabled = false

        val processId = "hammil_${UUID.randomUUID().toString().take(8)}"
        activeProcessId = processId

        if (!downloadDir.exists()) downloadDir.mkdirs()

        val displayTitle = info.title ?: "ملف محمّل"
        updateProgressNotification(displayTitle, 0, true)

        lifecycleScope.launch {
            try {
                val beforePaths = listMediaFiles().map { it.absolutePath }.toSet()

                val executeOnce: (Boolean) -> Unit = { embedThumb ->
                    val req = buildDownloadRequest(embedThumb)
                    YoutubeDL.getInstance().execute(req, processId) { progress, etaInSeconds, line ->
                        runOnUiThread {
                            if (progress >= 0f) {
                                val pct = progress.toInt().coerceIn(0, 100)
                                binding.progressBar.isIndeterminate = false
                                binding.progressBar.progress = pct
                                val etaText = if (etaInSeconds > 0) " • متبقي ${etaInSeconds}ث" else ""
                                binding.tvProgressStatus.text = "جاري التحميل $pct%$etaText"
                                updateProgressNotification(displayTitle, pct, false)
                            } else if (line.isNotBlank()) {
                                binding.tvProgressStatus.text = if (isAudioMode) "جاري المعالجة وإضافة الغلاف..." else "جاري دمج الفيديو والصوت..."
                            }
                        }
                    }
                }

                withContext(Dispatchers.IO) {
                    try {
                        executeOnce(isAudioMode)
                    } catch (e: Exception) {
                        // إذا فشل تضمين الغلاف فقط في الصوت، نعيد المحاولة بدون الغلاف
                        if (isAudioMode && (e.message?.lowercase()?.contains("thumbnail") == true)) {
                            executeOnce(false)
                        } else {
                            throw e
                        }
                    }
                }

                val newFiles = listMediaFiles().filter { it.absolutePath !in beforePaths }
                if (newFiles.isNotEmpty()) {
                    MediaScannerConnection.scanFile(
                        this@MainActivity,
                        newFiles.map { it.absolutePath }.toTypedArray(),
                        null,
                        null
                    )
                    val newest = newFiles.maxByOrNull { it.lastModified() }
                    if (newest != null) {
                        lastDownloadedFile = newest
                        binding.tvLastDownloadTitle.text = "تم الحفظ في Download/Hammil: ${newest.name}"
                        binding.cardLastDownload.visibility = View.VISIBLE
                        showCompletedNotification(newest)
                    }
                } else {
                    notificationManager.cancel(NOTIFICATION_ID)
                }

                saveHistoryItem(
                    title = displayTitle,
                    url = currentUrl,
                    platform = detectPlatform(currentUrl),
                    label = if (isAudioMode) "${selectedFormat.uppercase()} ${selectedQuality}kbps" else "${selectedFormat.uppercase()} $selectedQuality"
                )
                renderDownloadedFiles()
                renderHistory()
                showToast("تم الحفظ بنجاح في Download/Hammil")
            } catch (e: Exception) {
                notificationManager.cancel(NOTIFICATION_ID)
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

    private fun listMediaFiles(): List<File> {
        if (!downloadDir.exists()) return emptyList()
        val allowed = setOf("mp4", "webm", "mkv", "mp3", "m4a", "opus", "wav")
        return downloadDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in allowed }
            .sortedByDescending { it.lastModified() }
            .toList()
    }

    private fun getFileUri(file: File): Uri {
        return FileProvider.getUriForFile(
            this,
            "${applicationContext.packageName}.fileprovider",
            file
        )
    }

    private fun getMimeType(file: File): String {
        return when (file.extension.lowercase()) {
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "wav" -> "audio/wav"
            else -> "*/*"
        }
    }

    private fun openMediaFile(file: File) {
        if (!file.exists()) {
            showToast("الملف غير موجود")
            renderDownloadedFiles()
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(getFileUri(file), getMimeType(file))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "فتح باستخدام"))
        } catch (_: Exception) {
            showToast("لا يوجد تطبيق متاح لفتح هذا النوع من الملفات")
        }
    }

    private fun shareMediaFile(file: File) {
        if (!file.exists()) {
            showToast("الملف غير موجود")
            renderDownloadedFiles()
            return
        }
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = getMimeType(file)
                putExtra(Intent.EXTRA_STREAM, getFileUri(file))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "مشاركة عبر WhatsApp / Telegram / Messenger..."))
        } catch (_: Exception) {
            showToast("تعذّرت مشاركة الملف")
        }
    }

    private fun renderDownloadedFiles() {
        binding.layoutDownloadedFiles.removeAllViews()
        val files = listMediaFiles().take(15)
        if (files.isEmpty()) {
            binding.tvDownloadsEmpty.visibility = View.VISIBLE
            return
        }
        binding.tvDownloadsEmpty.visibility = View.GONE

        files.forEach { file ->
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_input)
                setPadding(24, 18, 24, 16)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 12 }
            }

            val tvName = TextView(this).apply {
                text = file.name
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                textSize = 13f
                maxLines = 1
            }
            val tvSize = TextView(this).apply {
                text = "${file.extension.uppercase()} • ${formatFileSize(file.length())}"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.cyan))
                textSize = 11f
            }

            val actionsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 8 }
            }

            val btnOpen = Button(this).apply {
                text = "فتح"
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.violet))
                setOnClickListener { openMediaFile(file) }
            }
            val btnShare = Button(this).apply {
                text = "مشاركة"
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.cyan))
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1F22D3EE"))
                setOnClickListener { shareMediaFile(file) }
            }
            val btnDelete = Button(this).apply {
                text = "حذف"
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.danger))
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#26FB7185"))
                setOnClickListener {
                    if (file.delete()) {
                        showToast("تم حذف الملف")
                        renderDownloadedFiles()
                    }
                }
            }

            val btnParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 8
            }
            actionsRow.addView(btnOpen, btnParams)
            actionsRow.addView(btnShare, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8 })
            actionsRow.addView(btnDelete, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f))

            container.addView(tvName)
            container.addView(tvSize)
            container.addView(actionsRow)
            binding.layoutDownloadedFiles.addView(container)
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
                setPadding(24, 18, 24, 18)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 12 }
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
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.violet_light))
                textSize = 11f
            }
            row.addView(tvTitle)
            row.addView(tvMeta)
            binding.layoutHistoryItems.addView(row)
        }
    }

    private fun translateError(exc: Exception): String {
        val fullMessage = exc.message.orEmpty()
        val errorLine = fullMessage.lines()
            .lastOrNull { it.trim().startsWith("ERROR:", ignoreCase = true) }
            ?.trim()
            ?: fullMessage.lines().lastOrNull { it.isNotBlank() && !it.trim().startsWith("WARNING:", ignoreCase = true) }?.trim()
            ?: fullMessage

        val raw = errorLine.lowercase()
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
            else -> "حدث خطأ: ${errorLine.take(220).ifBlank { "حاول مرة أخرى" }}"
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

    private fun formatFileSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format("%.1f MB", mb)
        return String.format("%.2f GB", mb / 1024.0)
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

    companion object {
        private const val CHANNEL_ID = "hammil_downloads"
        private const val NOTIFICATION_ID = 1001
    }
}
