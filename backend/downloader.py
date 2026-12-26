from __future__ import annotations

import os
import re
import shutil
import tempfile
import uuid
from dataclasses import dataclass
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

import yt_dlp


AUDIO_QUALITY_PRESETS = [
    {"label": "320kbps", "value": "320", "description": "جودة عالية جداً"},
    {"label": "192kbps", "value": "192", "description": "جودة متوازنة"},
    {"label": "128kbps", "value": "128", "description": "حجم أصغر"},
]

PLATFORM_PATTERNS = {
    "youtube": ("youtube.com", "youtu.be", "music.youtube.com"),
    "tiktok": ("tiktok.com", "vm.tiktok.com", "vt.tiktok.com"),
    "instagram": ("instagram.com", "instagr.am"),
    "facebook": ("facebook.com", "fb.watch", "fb.com"),
    "x": ("x.com", "twitter.com", "t.co"),
}


class DownloaderError(Exception):
    """خطأ مخصص يحمل رسالة عربية واضحة للمستخدم ورمز حالة HTTP مناسب."""

    def __init__(self, message: str, status_code: int = 400) -> None:
        super().__init__(message)
        self.message = message
        self.status_code = status_code


@dataclass
class DownloadResult:
    file_path: Path
    filename: str
    media_type: str
    title: str
    job_dir: Path


def is_ffmpeg_available() -> bool:
    return shutil.which("ffmpeg") is not None


def detect_platform(url: str) -> str:
    host = (urlparse(url).hostname or "").lower().lstrip("www.")
    for platform, domains in PLATFORM_PATTERNS.items():
        if any(host == d or host.endswith(f".{d}") for d in domains):
            return platform
    return "other"


def validate_url(url: str) -> str:
    cleaned = (url or "").strip()
    if not cleaned:
        raise DownloaderError("يرجى إدخال رابط الفيديو أو الموسيقى أولاً.", status_code=400)

    parsed = urlparse(cleaned)
    if parsed.scheme not in ("http", "https") or not parsed.netloc:
        raise DownloaderError(
            "الرابط غير صالح. يرجى التأكد من أنه يبدأ بـ https:// أو http://.",
            status_code=400,
        )

    if "." not in parsed.netloc:
        raise DownloaderError("صيغة الرابط غير صحيحة. يرجى التحقق من الرابط والمحاولة مجدداً.", status_code=400)

    return cleaned


def format_duration(seconds: int | float | None) -> str:
    if seconds is None or seconds < 0:
        return "غير محدد"
    total = int(round(seconds))
    hours, rem = divmod(total, 3600)
    minutes, secs = divmod(rem, 60)
    if hours > 0:
        return f"{hours}:{minutes:02d}:{secs:02d}"
    return f"{minutes:02d}:{secs:02d}"


def sanitize_filename(name: str, max_length: int = 120) -> str:
    # حذف الرموز غير المسموحة في أسماء الملفات مع الإبقاء على الحروف العربية والإنجليزية
    cleaned = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "", name or "")
    cleaned = re.sub(r"\s+", " ", cleaned).strip(" .")
    if not cleaned:
        cleaned = "blackhole-media"
    return cleaned[:max_length].rstrip(" .")


def translate_ytdlp_error(exc: Exception) -> DownloaderError:
    raw = str(exc).lower()

    if any(k in raw for k in ("private video", "this video is private", "sign in to confirm", "login required", "cookies")):
        return DownloaderError(
            "هذا المحتوى خاص أو يتطلب تسجيل الدخول ولا يمكن الوصول إليه.",
            status_code=403,
        )

    if any(k in raw for k in ("video unavailable", "not available", "has been removed", "deleted", "404", "does not exist")):
        return DownloaderError(
            "الفيديو غير متاح أو تم حذفه من المنصة.",
            status_code=404,
        )

    if any(k in raw for k in ("age-restricted", "confirm your age", "inappropriate")):
        return DownloaderError(
            "هذا المحتوى مقيّد بالعمر ولا يمكن تحميله دون توثيق الحساب.",
            status_code=403,
        )

    if any(k in raw for k in ("geo", "country", "blocked in your")):
        return DownloaderError(
            "هذا المحتوى محظور جغرافياً في موقع الخادم الحالي.",
            status_code=403,
        )

    if any(k in raw for k in ("unsupported url", "no suitable extractor", "is not a valid url")):
        return DownloaderError(
            "الرابط غير مدعوم أو غير صالح. جرّب رابطاً من YouTube أو TikTok أو Instagram أو Facebook أو X.",
            status_code=400,
        )

    if "ffmpeg" in raw:
        return DownloaderError(
            "أداة ffmpeg غير مثبتة على الخادم. يرجى تثبيتها لدمج الفيديو أو التحويل إلى MP3.",
            status_code=500,
        )

    if any(k in raw for k in ("too many requests", "429", "rate limit")):
        return DownloaderError(
            "تم إرسال طلبات كثيرة إلى المنصة. يرجى الانتظار قليلاً ثم المحاولة مرة أخرى.",
            status_code=429,
        )

    if any(k in raw for k in ("timed out", "timeout", "connection", "network")):
        return DownloaderError(
            "تعذّر الاتصال بالمنصة المصدر. يرجى التحقق من اتصال الإنترنت والمحاولة لاحقاً.",
            status_code=502,
        )

    return DownloaderError(
        "حدث خطأ أثناء معالجة الرابط أو استخراج البيانات. تأكد من صحة الرابط أو حاول مجدداً.",
        status_code=500,
    )


def _best_thumbnail(info: dict[str, Any]) -> str | None:
    thumb = info.get("thumbnail")
    if isinstance(thumb, str) and thumb.startswith(("http://", "https://")):
        return thumb

    thumbnails = info.get("thumbnails") or []
    valid = [t for t in thumbnails if isinstance(t, dict) and isinstance(t.get("url"), str)]
    if not valid:
        return None
    valid.sort(key=lambda t: (t.get("width") or 0) * (t.get("height") or 0), reverse=True)
    return valid[0]["url"]


def _extract_video_qualities(info: dict[str, Any]) -> list[dict[str, Any]]:
    formats = info.get("formats") or []
    by_height: dict[int, dict[str, Any]] = {}

    for fmt in formats:
        if not isinstance(fmt, dict):
            continue
        vcodec = fmt.get("vcodec")
        height = fmt.get("height")
        if not height or vcodec == "none":
            continue
        # تجاهل الجودات المنخفضة جداً غير العملية أو القيم غير الصحيحة
        if not isinstance(height, int) or height < 144:
            continue

        filesize = fmt.get("filesize") or fmt.get("filesize_approx")
        existing = by_height.get(height)
        if existing is None or (filesize and (not existing.get("filesize_approx") or filesize > existing["filesize_approx"])):
            by_height[height] = {
                "label": f"{height}p",
                "value": f"{height}p",
                "height": height,
                "filesize_approx": int(filesize) if filesize else None,
            }

    if not by_height:
        # في بعض المنصات (مثل بعض مقاطع X/Instagram) قد لا تتوفر height دقيقة
        return [
            {"label": "أفضل جودة", "value": "best", "height": None, "filesize_approx": None}
        ]

    # نُرجع الجودات الشائعة أولاً أو جميع الجودات مرتبة من الأعلى للأدنى
    qualities = sorted(by_height.values(), key=lambda item: item["height"], reverse=True)
    return qualities


def extract_info(url: str) -> dict[str, Any]:
    valid_url = validate_url(url)

    ydl_opts: dict[str, Any] = {
        "quiet": True,
        "no_warnings": True,
        "noplaylist": True,
        "skip_download": True,
        "extract_flat": False,
        "socket_timeout": 20,
    }

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(valid_url, download=False)
    except DownloaderError:
        raise
    except Exception as exc:
        raise translate_ytdlp_error(exc) from exc

    if not info:
        raise DownloaderError("تعذّر استخراج بيانات هذا الرابط.", status_code=404)

    # في حال أرجع الرابط قائمة تشغيل، نأخذ العنصر الأول فقط
    if "entries" in info and info["entries"]:
        first_entry = next((entry for entry in info["entries"] if entry), None)
        if first_entry:
            info = first_entry

    duration = info.get("duration")
    video_qualities = _extract_video_qualities(info)

    return {
        "url": valid_url,
        "id": info.get("id") or "",
        "title": info.get("title") or "بدون عنوان",
        "thumbnail": _best_thumbnail(info),
        "duration": duration,
        "duration_formatted": format_duration(duration),
        "uploader": info.get("uploader") or info.get("channel") or info.get("creator") or "",
        "platform": detect_platform(valid_url),
        "video_qualities": video_qualities,
        "audio_qualities": AUDIO_QUALITY_PRESETS,
        "ffmpeg_available": is_ffmpeg_available(),
    }


def _parse_height(quality: str | None) -> int | None:
    if not quality:
        return None
    match = re.search(r"(\d{3,4})", quality)
    return int(match.group(1)) if match else None


def _parse_audio_bitrate(quality: str | None) -> str:
    if not quality:
        return "192"
    match = re.search(r"(\d{2,3})", quality)
    if match and match.group(1) in {"64", "96", "128", "160", "192", "256", "320"}:
        return match.group(1)
    return "192"


def _find_output_file(job_dir: Path, preferred_ext: str) -> Path:
    candidates = [
        p for p in job_dir.iterdir()
        if p.is_file() and not p.name.endswith((".part", ".ytdl", ".temp", ".webp", ".jpg", ".jpeg", ".png", ".json"))
    ]
    preferred = [p for p in candidates if p.suffix.lower() == f".{preferred_ext}"]
    if preferred:
        return max(preferred, key=lambda p: p.stat().st_size)
    if candidates:
        return max(candidates, key=lambda p: p.stat().st_size)
    raise DownloaderError("اكتملت المعالجة لكن تعذّر العثور على الملف النهائي.", status_code=500)


def download_media(
    url: str,
    media_type: str,
    quality: str | None,
    base_temp_dir: Path,
) -> DownloadResult:
    valid_url = validate_url(url)

    if media_type not in ("video", "audio"):
        raise DownloaderError("نوع التحميل غير صالح. اختر video أو audio.", status_code=400)

    if media_type == "audio" and not is_ffmpeg_available():
        raise DownloaderError(
            "أداة ffmpeg غير مثبتة على الخادم، وهي مطلوبة لتحويل الصوت إلى صيغة MP3.",
            status_code=500,
        )

    base_temp_dir.mkdir(parents=True, exist_ok=True)
    job_dir = Path(tempfile.mkdtemp(prefix=f"bh_{uuid.uuid4().hex[:8]}_", dir=str(base_temp_dir)))

    try:
        output_template = str(job_dir / "%(title).120s.%(ext)s")
        ffmpeg_ok = is_ffmpeg_available()

        if media_type == "video":
            height = _parse_height(quality)
            if ffmpeg_ok:
                if height:
                    fmt = (
                        f"bestvideo[height<={height}][ext=mp4]+bestaudio[ext=m4a]/"
                        f"bestvideo[height<={height}]+bestaudio/"
                        f"best[height<={height}][ext=mp4]/"
                        f"best[height<={height}]/best"
                    )
                else:
                    fmt = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/best[ext=mp4]/best"
            else:
                # بدون ffmpeg نكتفي بأفضل ملف MP4 جاهز يحتوي على فيديو وصوت معاً
                if height:
                    fmt = f"best[height<={height}][ext=mp4]/best[height<={height}]/best"
                else:
                    fmt = "best[ext=mp4]/best"

            ydl_opts: dict[str, Any] = {
                "format": fmt,
                "outtmpl": output_template,
                "noplaylist": True,
                "quiet": True,
                "no_warnings": True,
                "restrictfilenames": False,
                "socket_timeout": 30,
                "retries": 3,
                "fragment_retries": 3,
            }
            if ffmpeg_ok:
                ydl_opts["merge_output_format"] = "mp4"

            expected_ext = "mp4"
            mime_type = "video/mp4"
        else:
            bitrate = _parse_audio_bitrate(quality)
            ydl_opts = {
                "format": "bestaudio/best",
                "outtmpl": output_template,
                "noplaylist": True,
                "quiet": True,
                "no_warnings": True,
                "writethumbnail": True,
                "socket_timeout": 30,
                "retries": 3,
                "fragment_retries": 3,
                "postprocessors": [
                    {
                        "key": "FFmpegExtractAudio",
                        "preferredcodec": "mp3",
                        "preferredquality": bitrate,
                    },
                    {
                        "key": "FFmpegMetadata",
                        "add_metadata": True,
                    },
                    {
                        "key": "EmbedThumbnail",
                        "already_have_thumbnail": False,
                    },
                ],
            }
            expected_ext = "mp3"
            mime_type = "audio/mpeg"

        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(valid_url, download=True)

        if "entries" in info and info["entries"]:
            info = next((e for e in info["entries"] if e), info)

        file_path = _find_output_file(job_dir, expected_ext)
        title = info.get("title") or file_path.stem
        final_ext = file_path.suffix.lstrip(".").lower() or expected_ext
        safe_filename = f"{sanitize_filename(title)}.{final_ext}"

        return DownloadResult(
            file_path=file_path,
            filename=safe_filename,
            media_type=mime_type,
            title=title,
            job_dir=job_dir,
        )
    except DownloaderError:
        shutil.rmtree(job_dir, ignore_errors=True)
        raise
    except Exception as exc:
        # في حال فشل تضمين الصورة المصغرة فقط في الصوت، نعيد المحاولة بدون EmbedThumbnail
        if media_type == "audio" and "thumbnail" in str(exc).lower():
            try:
                shutil.rmtree(job_dir, ignore_errors=True)
                job_dir.mkdir(parents=True, exist_ok=True)
                bitrate = _parse_audio_bitrate(quality)
                fallback_opts: dict[str, Any] = {
                    "format": "bestaudio/best",
                    "outtmpl": str(job_dir / "%(title).120s.%(ext)s"),
                    "noplaylist": True,
                    "quiet": True,
                    "no_warnings": True,
                    "socket_timeout": 30,
                    "retries": 3,
                    "postprocessors": [
                        {
                            "key": "FFmpegExtractAudio",
                            "preferredcodec": "mp3",
                            "preferredquality": bitrate,
                        },
                        {
                            "key": "FFmpegMetadata",
                            "add_metadata": True,
                        },
                    ],
                }
                with yt_dlp.YoutubeDL(fallback_opts) as ydl:
                    info = ydl.extract_info(valid_url, download=True)
                file_path = _find_output_file(job_dir, "mp3")
                title = info.get("title") or file_path.stem
                safe_filename = f"{sanitize_filename(title)}.mp3"
                return DownloadResult(
                    file_path=file_path,
                    filename=safe_filename,
                    media_type="audio/mpeg",
                    title=title,
                    job_dir=job_dir,
                )
            except Exception as fallback_exc:
                shutil.rmtree(job_dir, ignore_errors=True)
                raise translate_ytdlp_error(fallback_exc) from fallback_exc

        shutil.rmtree(job_dir, ignore_errors=True)
        raise translate_ytdlp_error(exc) from exc
