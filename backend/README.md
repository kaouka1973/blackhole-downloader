# BlackHole Downloader — Backend (FastAPI + yt-dlp)

واجهة برمجية (API) مبنية باستخدام **FastAPI** و**yt-dlp** و**ffmpeg** لاستخراج معلومات الفيديوهات والموسيقى وتحميلها بصيغة `MP4` أو تحويلها إلى `MP3` مع تضمين البيانات الوصفية والصورة المصغرة، وتنظيف تلقائي للملفات المؤقتة.

## المتطلبات الأساسية

1. **Python 3.10 أو أحدث**
   - على Windows: حمّله من [python.org](https://www.python.org/downloads/) وتأكد من تفعيل خيار **Add Python to PATH** أثناء التثبيت.
   - على Ubuntu/Debian:
     ```bash
     sudo apt update && sudo apt install python3 python3-pip python3-venv -y
     ```

2. **FFmpeg** (ضروري لدمج الفيديو والصوت بأعلى جودة، والتحويل إلى MP3 وتضمين الصورة المصغرة)
   - على Windows (باستخدام Winget):
     ```powershell
     winget install Gyan.FFmpeg
     ```
     أو عبر Chocolatey:
     ```powershell
     choco install ffmpeg
     ```
   - على Ubuntu/Debian:
     ```bash
     sudo apt install ffmpeg -y
     ```
   - على macOS:
     ```bash
     brew install ffmpeg
     ```
   - تأكد من التثبيت بأمر:
     ```bash
     ffmpeg -version
     ```

## خطوات التثبيت والتشغيل

1. انتقل إلى مجلد `backend`:
   ```bash
   cd backend
   ```

2. أنشئ بيئة افتراضية وفعّلها:
   - على Windows (PowerShell):
     ```powershell
     python -m venv .venv
     .venv\Scripts\Activate.ps1
     ```
   - على Linux / macOS:
     ```bash
     python3 -m venv .venv
     source .venv/bin/activate
     ```

3. ثبّت المكتبات (بما في ذلك `yt-dlp[default]`):
   ```bash
   pip install --upgrade pip
   pip install -r requirements.txt
   ```
   *(أو لتحديث `yt-dlp` لاحقاً عند تغير خوارزميات المنصات: `pip install -U "yt-dlp[default]"`)*

4. (اختياري) انسخ ملف الإعدادات:
   ```bash
   cp .env.example .env
   ```

5. شغّل الخادم:
   ```bash
   uvicorn main:app --host 0.0.0.0 --port 8000 --reload
   ```

سيعمل الـ API على:
- `http://localhost:8000`
- التوثيق التفاعلي (Swagger UI): `http://localhost:8000/docs`

## نقاط النهاية (Endpoints)

### `GET /api/health`
للتحقق من حالة الخادم وتوفر `ffmpeg`:
```json
{
  "status": "ok",
  "ffmpeg_available": true
}
```

### `POST /api/info`
يستخرج تفاصيل الفيديو/الصوت دون تحميل الملف.
- الطلب:
```json
{
  "url": "https://www.youtube.com/watch?v=..."
}
```
- الاستجابة:
```json
{
  "url": "https://www.youtube.com/watch?v=...",
  "title": "عنوان الفيديو",
  "thumbnail": "https://...",
  "duration": 215,
  "duration_formatted": "03:35",
  "uploader": "اسم القناة",
  "platform": "youtube",
  "video_qualities": [
    { "label": "1080p", "value": "1080p", "height": 1080, "filesize_approx": 42000000 }
  ],
  "audio_qualities": [
    { "label": "320kbps", "value": "320", "description": "جودة عالية جداً" }
  ],
  "ffmpeg_available": true
}
```

### `POST /api/download`
يقوم بتحميل الوسائط وتجهيزها وإرسالها مباشرة عبر `FileResponse` ثم حذف الملف المؤقت من السيرفر فوراً.
- الطلب:
```json
{
  "url": "https://www.youtube.com/watch?v=...",
  "type": "video",
  "quality": "1080p"
}
```
- للتحميل الصوتي (MP3):
```json
{
  "url": "https://www.youtube.com/watch?v=...",
  "type": "audio",
  "quality": "320"
}
```

## ملاحظة حول تنظيف الملفات المؤقتة
- يتم إنشاء مجلد فريد لكل طلب تحميل داخل `backend/tmp_downloads`.
- يُحذف المجلد تلقائياً فور اكتمال إرسال `FileResponse` عبر `BackgroundTask`.
- بالإضافة إلى ذلك، يعمل منظف دوري كل 5 دقائق لحذف أي ملفات مؤقتة مهجورة تجاوز عمرها `TEMP_TTL_SECONDS` (الافتراضي: 30 دقيقة).
