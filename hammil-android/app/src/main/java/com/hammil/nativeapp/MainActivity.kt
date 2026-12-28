package com.hammil.nativeapp

import android.Manifest
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.util.Patterns
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.ImageView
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
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private data class QueueItem(
    val url: String,
    val title: String,
    val isAudio: Boolean,
    val format: String,
    val quality: String
)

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
    private var showAllDownloads: Boolean = false
    private var showAllHistory: Boolean = false
    private var downloadsFilter: String = "all" // all | video | audio

    private val videoQualities = mutableListOf("1080p", "720p", "480p", "360p")
    private val audioQualities = listOf("320", "192", "128")

    private val historyPrefs by lazy { getSharedPreferences("hammil_history", Context.MODE_PRIVATE) }
    private val metaPrefs by lazy { getSharedPreferences("hammil_meta", Context.MODE_PRIVATE) }
    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    private val downloadDir: File
        get() {
            val folderPref = metaPrefs.getString("save_folder", "Download") ?: "Download"
            val baseDir = when (folderPref) {
                "Movies" -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                "Music" -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                else -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            }
            return File(baseDir, "Hammil")
        }

    private val downloadQueue = mutableListOf<QueueItem>()
    private var isProcessingQueue: Boolean = false

    private val pickLocalVideoLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            convertLocalVideoToMp3(uri)
        }
    }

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
        applyLanguage()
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
            binding.cardSearchResults.visibility = View.GONE
            binding.tvError.visibility = View.GONE
            binding.tvDetectedPlatform.visibility = View.GONE
            binding.etTrimStart.setText("")
            binding.etTrimEnd.setText("")
            currentInfo = null
        }

        binding.btnFetchInfo.setOnClickListener { fetchInfo() }
        binding.btnUpdateYtdlp.setOnClickListener { updateYtDlp(silent = false) }
        binding.btnSettings.setOnClickListener { showSettingsDialog() }
        binding.tvError.setOnClickListener { binding.tvError.visibility = View.GONE }
        binding.btnLocalToMp3.setOnClickListener {
            pickLocalVideoLauncher.launch(arrayOf("video/*"))
        }
        binding.btnAddToQueue.setOnClickListener { addCurrentToQueue() }
        binding.btnSaveThumbnail.setOnClickListener { saveCurrentThumbnailHd() }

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
            showToast(tr("تم تحديث قائمة تحميلاتي", "Liste actualisée", "Downloads refreshed"))
        }

        binding.btnClearHistory.setOnClickListener {
            historyPrefs.edit().remove("items").apply()
            renderHistory()
            showToast(tr("تم مسح سجل الروابط", "Historique effacé", "History cleared"))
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
        val input = binding.etUrl.text?.toString()?.trim().orEmpty()
        if (input.isBlank()) {
            showError("يرجى إدخال رابط فيديو أو كتابة كلمة للبحث في YouTube")
            return
        }

        if (!HammilApp.isEngineReady) {
            showError("المحرك لا يزال قيد التهيئة، انتظر لحظة وحاول مجدداً.")
            return
        }

        // إذا كتب المستخدم نصاً بدلاً من رابط، نبحث في YouTube تلقائياً!
        if (!input.startsWith("http://") && !input.startsWith("https://")) {
            searchYouTube(input)
            return
        }

        currentUrl = input
        binding.tvError.visibility = View.GONE
        binding.cardPreview.visibility = View.GONE
        binding.cardSearchResults.visibility = View.GONE
        binding.btnFetchInfo.isEnabled = false
        binding.btnFetchInfo.text = "جاري جلب التفاصيل..."

        lifecycleScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    val infoRequest = YoutubeDLRequest(input).apply {
                        addOption("--no-warnings")
                        addOption("--no-playlist")
                    }
                    YoutubeDL.getInstance().getInfo(infoRequest)
                }
                currentInfo = info
                populatePreview(info, input)
            } catch (e: Exception) {
                showError(translateError(e))
            } finally {
                binding.btnFetchInfo.isEnabled = true
                binding.btnFetchInfo.text = tr("جلب التفاصيل / بحث", "Analyser / Rechercher", "Fetch / Search")
            }
        }
    }

    private fun searchYouTube(query: String) {
        binding.tvError.visibility = View.GONE
        binding.cardPreview.visibility = View.GONE
        binding.cardSearchResults.visibility = View.GONE
        binding.btnFetchInfo.isEnabled = false
        binding.btnFetchInfo.text = "جاري البحث في YouTube..."

        lifecycleScope.launch {
            try {
                val jsonOut = withContext(Dispatchers.IO) {
                    val req = YoutubeDLRequest("ytsearch5:$query").apply {
                        addOption("--flat-playlist")
                        addOption("--dump-single-json")
                        addOption("--no-warnings")
                    }
                    YoutubeDL.getInstance().execute(req).out
                }
                val root = JSONObject(jsonOut)
                val entries = root.optJSONArray("entries") ?: JSONArray()
                binding.layoutSearchResults.removeAllViews()

                if (entries.length() == 0) {
                    showError("لم يتم العثور على نتائج لـ «$query».")
                    return@launch
                }

                for (i in 0 until entries.length()) {
                    val item = entries.optJSONObject(i) ?: continue
                    val videoId = item.optString("id")
                    val videoUrl = item.optString("url").takeIf { it.startsWith("http") }
                        ?: if (videoId.isNotBlank()) "https://www.youtube.com/watch?v=$videoId" else continue
                    val title = item.optString("title", "بدون عنوان")
                    val uploader = item.optString("uploader", item.optString("channel", ""))
                    val duration = item.optInt("duration", 0)

                    val row = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.bg_input)
                        setPadding(24, 18, 24, 18)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = 10 }
                        setOnClickListener {
                            binding.etUrl.setText(videoUrl)
                            binding.cardSearchResults.visibility = View.GONE
                            fetchInfo()
                        }
                    }
                    val tvTitle = TextView(this@MainActivity).apply {
                        text = title
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                        textSize = 13f
                        maxLines = 2
                    }
                    val metaText = listOfNotNull(
                        uploader.takeIf { it.isNotBlank() },
                        formatDuration(duration).takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                    val tvMeta = TextView(this@MainActivity).apply {
                        text = metaText.ifBlank { "YouTube" }
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.cyan))
                        textSize = 11f
                    }
                    row.addView(tvTitle)
                    row.addView(tvMeta)
                    binding.layoutSearchResults.addView(row)
                }
                binding.cardSearchResults.visibility = View.VISIBLE
            } catch (e: Exception) {
                showError(translateError(e))
            } finally {
                binding.btnFetchInfo.isEnabled = true
                binding.btnFetchInfo.text = tr("جلب التفاصيل / بحث", "Analyser / Rechercher", "Fetch / Search")
            }
        }
    }

    private fun isOnWifi(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun lang(): String = metaPrefs.getString("app_lang", "ar") ?: "ar"

    private fun tr(ar: String, fr: String, en: String): String = when (lang()) {
        "fr" -> fr
        "en" -> en
        else -> ar
    }

    private fun applyLanguage() {
        val isRtl = lang() == "ar"
        binding.root.layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        binding.tvTagline.text = tr(
            "حمّل الفيديوهات والموسيقى مباشرة على هاتفك بدون سيرفر",
            "Téléchargez vidéos et musiques directement sans serveur",
            "Download videos & music directly on your phone without a server"
        )
        binding.tvEngineStatus.text = if (HammilApp.isEngineReady) {
            tr("المحرك جاهز (بدون سيرفر)", "Moteur prêt (sans serveur)", "Engine ready (serverless)")
        } else {
            tr("جاري تهيئة المحرك...", "Initialisation...", "Initializing engine...")
        }
        binding.btnUpdateYtdlp.text = tr("تحديث yt-dlp", "MàJ yt-dlp", "Update yt-dlp")
        binding.btnSettings.text = tr("إعدادات", "Paramètres", "Settings")
        binding.tvUrlLabel.text = tr(
            "أدخل رابطاً أو ابحث في YouTube",
            "Collez un lien ou recherchez sur YouTube",
            "Enter a link or search YouTube"
        )
        binding.etUrl.hint = tr(
            "رابط فيديو أو اسم للبحث في YouTube...",
            "Lien vidéo ou recherche YouTube...",
            "Video URL or YouTube search..."
        )
        binding.btnPaste.text = tr("لصق", "Coller", "Paste")
        binding.btnClear.text = tr("مسح", "Effacer", "Clear")
        binding.btnFetchInfo.text = tr("جلب التفاصيل / بحث", "Analyser / Rechercher", "Fetch / Search")
        binding.btnLocalToMp3.text = tr(
            "تحويل فيديو من الهاتف إلى MP3",
            "Convertir une vidéo locale en MP3",
            "Convert local video to MP3"
        )
        binding.tvSearchHeader.text = tr(
            "نتائج البحث في YouTube (اضغط لاختيار فيديو)",
            "Résultats YouTube (appuyez pour choisir)",
            "YouTube results (tap to select)"
        )
        binding.btnOpenLast.text = tr("فتح الملف", "Ouvrir", "Open file")
        binding.btnShareLast.text = tr("مشاركة", "Partager", "Share")
        binding.btnModeVideo.text = tr("فيديو", "Vidéo", "Video")
        binding.btnModeAudio.text = tr("صوت", "Audio", "Audio")
        binding.tvTrimLabel.text = tr(
            "قص مقطع محدد (اختياري):",
            "Découper un extrait (optionnel) :",
            "Trim clip (optional):"
        )
        binding.etTrimStart.hint = tr("من (مثال: 0:30)", "Début (ex: 0:30)", "Start (e.g. 0:30)")
        binding.etTrimEnd.hint = tr("إلى (مثال: 1:15)", "Fin (ex: 1:15)", "End (e.g. 1:15)")
        binding.cbSubtitles.text = tr("ترجمة عربية (.srt)", "Sous-titres AR (.srt)", "Arabic subtitles (.srt)")
        binding.cbPlaylist.text = tr("قائمة تشغيل كاملة", "Playlist complète", "Full playlist")
        binding.btnAddToQueue.text = tr("+ للطابور", "+ File", "+ Queue")
        binding.btnSaveThumbnail.text = tr("حفظ الغلاف HD", "Miniature HD", "Cover HD")
        binding.btnRefreshDownloads.text = tr("تحديث", "Actualiser", "Refresh")
        binding.tvDownloadsEmpty.text = tr("لا توجد ملفات محمّلة بعد", "Aucun fichier téléchargé", "No downloaded files yet")
        binding.tvHistoryHeader.text = tr("سجل الروابط", "Historique des liens", "Link history")
        binding.btnClearHistory.text = tr("مسح الكل", "Tout effacer", "Clear all")
        binding.tvHistoryEmpty.text = tr(
            "ستظهر هنا آخر الروابط التي قمت بتحميلها",
            "Vos derniers liens téléchargés apparaîtront ici",
            "Your recently downloaded links will appear here"
        )
        binding.btnCancel.text = tr("إلغاء", "Annuler", "Cancel")
        updateDownloadButtonText()
        renderDownloadedFiles()
    }

    private fun showSettingsDialog() {
        val wifiOnly = metaPrefs.getBoolean("wifi_only", false)
        val saveFolder = metaPrefs.getString("save_folder", "Download") ?: "Download"
        val defaultQuality = metaPrefs.getString("default_quality", "720p") ?: "720p"
        val langLabel = when (lang()) {
            "fr" -> "Français"
            "en" -> "English"
            else -> "العربية"
        }

        val items = arrayOf(
            "${tr("اللغة", "Langue", "Language")}: $langLabel",
            "${tr("التحميل عبر الواي فاي فقط", "Wi-Fi uniquement", "Wi-Fi only")}: ${if (wifiOnly) "✓" else "✗"}",
            "${tr("مجلد الحفظ", "Dossier", "Save folder")}: $saveFolder/Hammil",
            "${tr("الجودة الافتراضية", "Qualité par défaut", "Default quality")}: $defaultQuality"
        )

        AlertDialog.Builder(this)
            .setTitle("${tr("إعدادات حمّل", "Paramètres Hammil", "Hammil Settings")} (v3.2.0)")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val langs = arrayOf("العربية", "Français", "English")
                        val codes = arrayOf("ar", "fr", "en")
                        AlertDialog.Builder(this)
                            .setTitle(tr("اختر اللغة", "Choisir la langue", "Choose language"))
                            .setItems(langs) { _, idx ->
                                metaPrefs.edit().putString("app_lang", codes[idx]).apply()
                                applyLanguage()
                                showToast(tr("تم تغيير اللغة إلى العربية", "Langue changée en Français", "Language changed to English"))
                            }
                            .show()
                    }
                    1 -> {
                        metaPrefs.edit().putBoolean("wifi_only", !wifiOnly).apply()
                        showToast(
                            if (!wifiOnly) tr("تم تفعيل التحميل عبر الواي فاي فقط", "Mode Wi-Fi uniquement activé", "Wi-Fi only enabled")
                            else tr("تم السماح بالتحميل عبر البيانات", "Données mobiles autorisées", "Mobile data allowed")
                        )
                    }
                    2 -> {
                        val folders = arrayOf("Download", "Movies", "Music")
                        AlertDialog.Builder(this)
                            .setTitle(tr("اختر مجلد الحفظ", "Choisir le dossier", "Choose save folder"))
                            .setItems(folders) { _, idx ->
                                metaPrefs.edit().putString("save_folder", folders[idx]).apply()
                                renderDownloadedFiles()
                                showToast("${folders[idx]}/Hammil")
                            }
                            .show()
                    }
                    3 -> {
                        val qs = arrayOf("1080p", "720p", "480p", "360p")
                        AlertDialog.Builder(this)
                            .setTitle(tr("الجودة الافتراضية للفيديو", "Qualité vidéo par défaut", "Default video quality"))
                            .setItems(qs) { _, idx ->
                                metaPrefs.edit().putString("default_quality", qs[idx]).apply()
                                showToast(qs[idx])
                            }
                            .show()
                    }
                }
            }
            .setPositiveButton(tr("إغلاق", "Fermer", "Close"), null)
            .show()
    }

    private fun saveCurrentThumbnailHd() {
        val info = currentInfo ?: return
        val thumbUrl = info.thumbnail
        if (thumbUrl.isNullOrBlank()) {
            showToast("لا توجد صورة مصغرة متاحة")
            return
        }
        lifecycleScope.launch {
            try {
                val savedFile = withContext(Dispatchers.IO) {
                    val bmp = loadBitmap(thumbUrl) ?: throw Exception("فشل تحميل الصورة")
                    val picsDir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "Hammil"
                    )
                    if (!picsDir.exists()) picsDir.mkdirs()
                    val safeName = (info.title ?: "thumbnail")
                        .replace(Regex("[<>:\"/\\\\|?*]"), "")
                        .take(50)
                        .trim()
                        .ifBlank { "thumbnail" }
                    val out = File(picsDir, "${safeName}_${System.currentTimeMillis() % 10000}.jpg")
                    FileOutputStream(out).use { fos ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 95, fos)
                    }
                    out
                }
                MediaScannerConnection.scanFile(this@MainActivity, arrayOf(savedFile.absolutePath), null, null)
                showToast("تم حفظ الغلاف في Pictures/Hammil")
            } catch (_: Exception) {
                showError("تعذّر حفظ الصورة المصغرة.")
            }
        }
    }

    private fun addCurrentToQueue() {
        val info = currentInfo ?: return
        if (currentUrl.isBlank()) return
        val item = QueueItem(
            url = currentUrl,
            title = info.title ?: "ملف بدون عنوان",
            isAudio = isAudioMode,
            format = selectedFormat,
            quality = selectedQuality
        )
        downloadQueue.add(item)
        renderQueue()
        showToast("تمت الإضافة لطابور التحميل")
        if (!isDownloading && !isProcessingQueue) {
            processNextInQueue()
        }
    }

    private fun renderQueue() {
        if (downloadQueue.isEmpty()) {
            binding.cardQueue.visibility = View.GONE
            return
        }
        binding.cardQueue.visibility = View.VISIBLE
        binding.tvQueueTitle.text = "طابور التحميل (${downloadQueue.size})"
        binding.layoutQueueItems.removeAllViews()
        downloadQueue.forEachIndexed { idx, item ->
            val tv = TextView(this).apply {
                text = "${idx + 1}. ${item.title} (${item.format.uppercase()} • ${item.quality})"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                textSize = 12f
                maxLines = 1
                setPadding(4, 6, 4, 6)
            }
            binding.layoutQueueItems.addView(tv)
        }
    }

    private fun processNextInQueue() {
        if (downloadQueue.isEmpty() || isDownloading) {
            isProcessingQueue = false
            return
        }
        isProcessingQueue = true
        val next = downloadQueue.removeAt(0)
        renderQueue()
        currentUrl = next.url
        isAudioMode = next.isAudio
        selectedFormat = next.format
        selectedQuality = next.quality
        startDownload(overrideTitle = next.title)
    }

    private fun findFfmpegBinary(): Pair<File, String>? {
        val candidates = listOf(
            File(noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
            File(filesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
            File(applicationInfo.nativeLibraryDir, "libffmpeg.so")
        )
        val bin = candidates.firstOrNull { it.exists() } ?: return null
        val libDirs = listOfNotNull(
            File(noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").takeIf { it.exists() }?.absolutePath,
            File(filesDir, "youtubedl-android/packages/ffmpeg/usr/lib").takeIf { it.exists() }?.absolutePath,
            applicationInfo.nativeLibraryDir
        ).distinct().joinToString(":")
        return bin to libDirs
    }

    private fun resolveDisplayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(idx) ?: "video_${System.currentTimeMillis()}"
            }
        }
        return "video_${System.currentTimeMillis()}"
    }

    private fun convertLocalVideoToMp3(uri: Uri) {
        if (!HammilApp.isEngineReady) {
            showError(tr("المحرك لا يزال قيد التهيئة، انتظر لحظة.", "Le moteur démarre...", "Engine is still initializing."))
            return
        }

        binding.layoutProgress.visibility = View.VISIBLE
        binding.progressBar.isIndeterminate = true
        binding.tvProgressStatus.text = tr("جاري تحويل الفيديو إلى MP3...", "Conversion en MP3...", "Converting video to MP3...")
        binding.btnLocalToMp3.isEnabled = false

        lifecycleScope.launch {
            var tempInput: File? = null
            try {
                val outFile = withContext(Dispatchers.IO) {
                    val rawName = resolveDisplayName(uri).substringBeforeLast(".")
                    val safeName = rawName.replace(Regex("[<>:\"/\\\\|?*]"), "").take(70).trim().ifBlank { "audio" }
                    val inputFile = File(cacheDir, "convert_${System.currentTimeMillis()}.mp4")
                    tempInput = inputFile
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(inputFile).use { output -> input.copyTo(output) }
                    } ?: throw Exception("تعذّرت قراءة ملف الفيديو")

                    if (!downloadDir.exists()) downloadDir.mkdirs()
                    val outputMp3 = File(downloadDir, "$safeName.mp3")

                    // نستخدم YoutubeDL مع --enable-file-urls لأنه يضبط بيئة ومكتبات ffmpeg تلقائياً
                    val req = YoutubeDLRequest("file://${inputFile.absolutePath}").apply {
                        addOption("--enable-file-urls")
                        addOption("--no-warnings")
                        addOption("-x")
                        addOption("--audio-format", "mp3")
                        addOption("--audio-quality", "192K")
                        addOption("-o", outputMp3.absolutePath)
                    }
                    YoutubeDL.getInstance().execute(req)

                    if (!outputMp3.exists() || outputMp3.length() == 0L) {
                        throw Exception(tr("تعذّر إنشاء ملف MP3. تأكد أن الفيديو يحتوي على صوت.", "Impossible de créer le MP3.", "Failed to create MP3."))
                    }
                    outputMp3
                }

                MediaScannerConnection.scanFile(this@MainActivity, arrayOf(outFile.absolutePath), null, null)
                recordDownloadedFile(outFile)
                lastDownloadedFile = outFile
                binding.tvLastDownloadTitle.text = "${tr("تم التحويل إلى MP3:", "Converti en MP3 :", "Converted to MP3:")} ${outFile.name}"
                binding.cardLastDownload.visibility = View.VISIBLE
                renderDownloadedFiles()
                showToast(tr("تم التحويل إلى MP3 بنجاح", "Conversion MP3 réussie", "Converted to MP3 successfully"))
            } catch (e: Exception) {
                showError(translateError(e))
            } finally {
                tempInput?.delete()
                binding.layoutProgress.visibility = View.GONE
                binding.btnLocalToMp3.isEnabled = true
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
        binding.tvQualityLabel.text = if (isAudioMode) {
            tr("اختر جودة الصوت:", "Qualité audio :", "Audio quality:")
        } else {
            tr("اختر جودة الفيديو:", "Qualité vidéo :", "Video quality:")
        }

        val defaultChoice = if (isAudioMode) {
            "192"
        } else {
            val savedDefault = metaPrefs.getString("default_quality", "720p") ?: "720p"
            choices.firstOrNull { it == savedDefault }
                ?: choices.firstOrNull { it == "720p" }
                ?: choices.firstOrNull()
                ?: "best"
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
        val prefix = tr("تحميل الآن", "Télécharger", "Download")
        val label = if (isAudioMode) {
            "$prefix ($ext • ${selectedQuality}kbps)"
        } else if (selectedQuality == "best") {
            "$prefix ($ext • ${tr("أفضل جودة", "Meilleure", "Best")})"
        } else {
            "$prefix ($ext • $selectedQuality)"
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

    private fun startDownload(overrideTitle: String? = null) {
        if (isDownloading || currentUrl.isBlank()) return
        val displayTitle = overrideTitle ?: currentInfo?.title ?: "ملف محمّل"

        if (metaPrefs.getBoolean("wifi_only", false) && !isOnWifi()) {
            showError("وضع «الواي فاي فقط» مفعّل في الإعدادات. اتصل بالواي فاي أو أوقف الخيار من زر الإعدادات.")
            return
        }

        isDownloading = true
        binding.tvError.visibility = View.GONE
        binding.layoutProgress.visibility = View.VISIBLE
        binding.progressBar.isIndeterminate = true
        binding.tvProgressStatus.text = if (isAudioMode) "جاري الاستخراج والتحويل..." else "جاري تجهيز الفيديو..."
        binding.btnDownload.isEnabled = false

        val processId = "hammil_${UUID.randomUUID().toString().take(8)}"
        activeProcessId = processId

        if (!downloadDir.exists()) downloadDir.mkdirs()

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
                        recordDownloadedFile(newest)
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
                if (downloadQueue.isNotEmpty()) {
                    processNextInQueue()
                } else {
                    isProcessingQueue = false
                }
            }
        }
    }

    private fun listMediaFiles(): List<File> {
        val allowed = setOf("mp4", "webm", "mkv", "mp3", "m4a", "opus", "wav")
        val found = linkedMapOf<String, File>()

        // 1. فحص مجلد الحفظ الحالي مباشرة
        if (downloadDir.exists()) {
            downloadDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in allowed }
                .forEach { found[it.absolutePath] = it }
        }

        // 2. فحص جميع المجلدات الثلاثة المحتملة (Download/Movies/Music)/Hammil
        val allDirs = listOf(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Hammil"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Hammil"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Hammil")
        )
        allDirs.forEach { dir ->
            if (dir.exists()) {
                dir.walkTopDown()
                    .filter { it.isFile && it.extension.lowercase() in allowed }
                    .forEach { found[it.absolutePath] = it }
            }
        }

        // 3. استرجاع الملفات المسجلة داخل SharedPreferences (يعمل دائماً حتى مع قيود Scoped Storage)
        val savedRaw = metaPrefs.getString("saved_file_paths", "[]") ?: "[]"
        try {
            val arr = JSONArray(savedRaw)
            for (i in 0 until arr.length()) {
                val path = arr.optString(i)
                if (path.isNotBlank()) {
                    val f = File(path)
                    if (f.exists() && f.isFile && f.extension.lowercase() in allowed) {
                        found[f.absolutePath] = f
                    }
                }
            }
        } catch (_: Exception) {
        }

        // 4. فحص MediaStore على Android 10+ لإظهار ملفات Hammil حتى بعد حذف التطبيق وإعادة تثبيته
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val projection = arrayOf(android.provider.MediaStore.MediaColumns.DATA)
                val selection = "${android.provider.MediaStore.MediaColumns.DATA} LIKE ?"
                val selectionArgs = arrayOf("%/Hammil/%")
                val uris = listOf(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                )
                uris.forEach { contentUri ->
                    contentResolver.query(contentUri, projection, selection, selectionArgs, null)?.use { cursor ->
                        val dataIdx = cursor.getColumnIndex(android.provider.MediaStore.MediaColumns.DATA)
                        while (dataIdx >= 0 && cursor.moveToNext()) {
                            val path = cursor.getString(dataIdx) ?: continue
                            val f = File(path)
                            if (f.exists() && f.isFile && f.extension.lowercase() in allowed) {
                                found[f.absolutePath] = f
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        return found.values.sortedByDescending { it.lastModified() }
    }

    private fun recordDownloadedFile(file: File) {
        val savedRaw = metaPrefs.getString("saved_file_paths", "[]") ?: "[]"
        val arr = try { JSONArray(savedRaw) } catch (_: Exception) { JSONArray() }
        val newArr = JSONArray()
        newArr.put(file.absolutePath)
        for (i in 0 until minOf(arr.length(), 49)) {
            val path = arr.optString(i)
            if (path.isNotBlank() && path != file.absolutePath) {
                newArr.put(path)
            }
        }
        metaPrefs.edit().putString("saved_file_paths", newArr.toString()).apply()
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

    private fun formatRelativeDate(timeMs: Long): String {
        val diffSec = maxOf(0L, (System.currentTimeMillis() - timeMs) / 1000L)
        return when {
            diffSec < 60 -> tr("الآن", "à l'instant", "just now")
            diffSec < 3600 -> {
                val m = diffSec / 60
                tr("منذ $m د", "il y a $m min", "${m}m ago")
            }
            diffSec < 86400 -> {
                val h = diffSec / 3600
                tr("منذ $h س", "il y a $h h", "${h}h ago")
            }
            else -> {
                val d = diffSec / 86400
                tr("منذ $d ي", "il y a $d j", "${d}d ago")
            }
        }
    }

    private fun loadLocalVideoThumbnail(file: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun renderDownloadedFiles() {
        binding.layoutDownloadedFiles.removeAllViews()
        val allFiles = listMediaFiles()
        val totalBytes = allFiles.sumOf { it.length() }
        val baseTitle = tr("تحميلاتي", "Mes téléchargements", "My Downloads")
        binding.tvDownloadsHeader.text = if (allFiles.isNotEmpty()) {
            "$baseTitle • ${formatFileSize(totalBytes)}"
        } else {
            "$baseTitle (${metaPrefs.getString("save_folder", "Download")}/Hammil)"
        }

        if (allFiles.isEmpty()) {
            binding.tvDownloadsEmpty.visibility = View.VISIBLE
            return
        }

        // شريط تصفية أنيق: الكل / فيديو / صوت
        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6); bottomMargin = dp(4) }
        }
        val filterOptions = listOf(
            "all" to tr("الكل", "Tout", "All"),
            "video" to tr("فيديو", "Vidéo", "Video"),
            "audio" to tr("صوت", "Audio", "Audio")
        )
        filterOptions.forEach { (key, label) ->
            val active = downloadsFilter == key
            val pill = Button(this).apply {
                text = label
                textSize = 11f
                isAllCaps = false
                setTextColor(
                    if (active) Color.WHITE
                    else ContextCompat.getColor(this@MainActivity, R.color.text_secondary)
                )
                backgroundTintList = ColorStateList.valueOf(
                    if (active) ContextCompat.getColor(this@MainActivity, R.color.violet)
                    else Color.parseColor("#18FFFFFF")
                )
                setPadding(dp(8), 0, dp(8), 0)
                setOnClickListener {
                    downloadsFilter = key
                    renderDownloadedFiles()
                }
            }
            filterRow.addView(
                pill,
                LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) }
            )
        }
        binding.layoutDownloadedFiles.addView(filterRow)

        val videoExts = setOf("mp4", "webm", "mkv")
        val audioExts = setOf("mp3", "m4a", "opus", "wav")
        val filteredFiles = when (downloadsFilter) {
            "video" -> allFiles.filter { it.extension.lowercase() in videoExts }
            "audio" -> allFiles.filter { it.extension.lowercase() in audioExts }
            else -> allFiles
        }

        if (filteredFiles.isEmpty()) {
            binding.tvDownloadsEmpty.text = tr(
                "لا توجد ملفات في هذا القسم",
                "Aucun fichier dans cette catégorie",
                "No files in this category"
            )
            binding.tvDownloadsEmpty.visibility = View.VISIBLE
            return
        }
        binding.tvDownloadsEmpty.visibility = View.GONE

        // عرض آخر 3 تحميلات فقط افتراضياً، مع زر عرض الكل
        val visibleFiles = if (showAllDownloads) filteredFiles else filteredFiles.take(3)

        visibleFiles.forEach { file ->
            val isAudio = file.extension.lowercase() in audioExts
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_input)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }

            // صف المعاينة المصغّرة + الاسم + التفاصيل
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }

            if (isAudio) {
                val audioBadge = TextView(this).apply {
                    text = "♪"
                    textSize = 22f
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.cyan))
                    setBackgroundColor(Color.parseColor("#1F22D3EE"))
                }
                topRow.addView(audioBadge, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(10) })
            } else {
                val thumbView = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Color.parseColor("#1A1B2E"))
                }
                topRow.addView(thumbView, LinearLayout.LayoutParams(dp(72), dp(54)).apply { marginEnd = dp(10) })
                lifecycleScope.launch {
                    val bmp = withContext(Dispatchers.IO) { loadLocalVideoThumbnail(file) }
                    if (bmp != null) {
                        thumbView.setImageBitmap(bmp)
                    }
                }
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvName = TextView(this).apply {
                text = file.name
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                textSize = 13f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val tvSize = TextView(this).apply {
                text = "${file.extension.uppercase()} • ${formatFileSize(file.length())} • ${formatRelativeDate(file.lastModified())}"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.cyan))
                textSize = 11f
            }
            infoCol.addView(tvName)
            infoCol.addView(tvSize)
            topRow.addView(infoCol)

            val actionsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }

            val btnOpen = Button(this).apply {
                text = tr("فتح", "Ouvrir", "Open")
                textSize = 11f
                isAllCaps = false
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.violet))
                setOnClickListener { openMediaFile(file) }
            }
            val btnShare = Button(this).apply {
                text = tr("مشاركة", "Partager", "Share")
                textSize = 11f
                isAllCaps = false
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.cyan))
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1F22D3EE"))
                setOnClickListener { shareMediaFile(file) }
            }
            val btnDelete = Button(this).apply {
                text = tr("حذف", "Suppr.", "Delete")
                textSize = 11f
                isAllCaps = false
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.danger))
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#26FB7185"))
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(tr("تأكيد الحذف", "Confirmer la suppression", "Confirm delete"))
                        .setMessage(file.name)
                        .setPositiveButton(tr("حذف", "Supprimer", "Delete")) { _, _ ->
                            if (file.delete()) {
                                showToast(tr("تم حذف الملف", "Fichier supprimé", "File deleted"))
                                renderDownloadedFiles()
                            }
                        }
                        .setNegativeButton(tr("إلغاء", "Annuler", "Cancel"), null)
                        .show()
                }
            }

            actionsRow.addView(btnOpen, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(6) })
            actionsRow.addView(btnShare, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(6) })
            actionsRow.addView(btnDelete, LinearLayout.LayoutParams(0, dp(38), 0.85f))

            container.addView(topRow)
            container.addView(actionsRow)
            binding.layoutDownloadedFiles.addView(container)
        }

        // زر عرض الكل / عرض آخر 3 فقط
        if (filteredFiles.size > 3) {
            val btnToggleAll = Button(this).apply {
                text = if (showAllDownloads) {
                    tr("عرض آخر 3 فقط ▲", "Afficher les 3 derniers ▲", "Show last 3 only ▲")
                } else {
                    tr(
                        "عرض الكل (${filteredFiles.size}) ▼",
                        "Voir tout (${filteredFiles.size}) ▼",
                        "Show all (${filteredFiles.size}) ▼"
                    )
                }
                textSize = 12f
                isAllCaps = false
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.violet_light))
                backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.violet_bg))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(40)
                ).apply { topMargin = dp(10) }
                setOnClickListener {
                    showAllDownloads = !showAllDownloads
                    renderDownloadedFiles()
                }
            }
            binding.layoutDownloadedFiles.addView(btnToggleAll)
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

        val limit = if (showAllHistory) arr.length() else minOf(arr.length(), 3)
        for (i in 0 until limit) {
            val item = arr.optJSONObject(i) ?: continue
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_input)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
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
                ellipsize = android.text.TextUtils.TruncateAt.END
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

        if (arr.length() > 3) {
            val btnToggleHistory = Button(this).apply {
                text = if (showAllHistory) {
                    tr("عرض آخر 3 فقط ▲", "Afficher les 3 derniers ▲", "Show last 3 only ▲")
                } else {
                    tr(
                        "عرض الكل (${arr.length()}) ▼",
                        "Voir tout (${arr.length()}) ▼",
                        "Show all (${arr.length()}) ▼"
                    )
                }
                textSize = 12f
                isAllCaps = false
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.violet_light))
                backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.violet_bg))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(38)
                ).apply { topMargin = dp(10) }
                setOnClickListener {
                    showAllHistory = !showAllHistory
                    renderHistory()
                }
            }
            binding.layoutHistoryItems.addView(btnToggleHistory)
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
