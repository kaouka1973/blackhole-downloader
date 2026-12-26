# BlackHole Downloader

تطبيق ويب متكامل (جاهز للعمل على الكمبيوتر والهاتف) بوضع داكن عصري ودعم كامل للغة العربية (RTL) لتحميل الفيديوهات والموسيقى من الروابط:
**YouTube • TikTok • Instagram • Facebook • X**

## هيكل المشروع

```text
blackhole-downloader/
├── .github/workflows/build-apk.yml   # بناء ملف APK تلقائياً عبر GitHub Actions
├── backend/                          # FastAPI + yt-dlp + ffmpeg
└── frontend/                         # React + Vite + Tailwind CSS + PWA + Capacitor
```

## التشغيل السريع

### 1. تشغيل الـ Backend
راجع التفاصيل الكاملة في [backend/README.md](backend/README.md).
```bash
cd backend
python -m venv .venv
# Windows: .venv\Scripts\Activate.ps1
# Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
uvicorn main:app --host 0.0.0.0 --port 8000 --reload
```

### 2. تشغيل الـ Frontend
```bash
cd frontend
npm install
npm run dev
```
سيعمل التطبيق على `http://localhost:5173`.
وللفتح من الهاتف على نفس شبكة الواي فاي، افتح العنوان الذي يظهر في الطرفية (`http://<IP-جهازك>:5173`).

---

## تثبيت التطبيق على الهاتف (خياران)

### الخيار 1: التثبيت المباشر كـ PWA (بدون APK)
1. افتح التطبيق في متصفح **Chrome** على أندرويد (أو **Safari** على iPhone).
2. اضغط زر **«تثبيت التطبيق»** أعلى التطبيق، أو من قائمة المتصفح اختر **Add to Home screen / إضافة إلى الشاشة الرئيسية**.
3. اضغط زر **«الخادم»** أعلى التطبيق واضبط عنوان الـ Backend (مثل `http://192.168.1.15:8000` أو رابط السيرفر السحابي).

### الخيار 2: الحصول على ملف APK جاهز عبر GitHub Actions (بدون تثبيت Android Studio)
1. ارفع هذا المشروع إلى مستودع على **GitHub**.
2. افتح تبويب **Actions** ثم شغّل **Build Android APK** (أو يعمل تلقائياً عند كل `push` على فرع `main`).
3. بعد انتهاء البناء (حوالي دقيقتين)، ستجد ملف **`BlackHole-debug-apk`** في قسم **Artifacts** جاهزاً للتحميل والتثبيت مباشرة على أندرويد.
4. بعد تثبيت الـ APK، افتح زر **«الخادم»** داخل التطبيق وأدخل رابط الـ Backend الشغّال.

#### أو بناء الـ APK محلياً عبر Android Studio
```bash
cd frontend
npm install
npm run build
npm run cap:add:android
npm run cap:sync
npm run cap:open:android
```
ثم من Android Studio اختر: **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
