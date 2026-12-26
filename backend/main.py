from __future__ import annotations

import asyncio
import contextlib
import os
import shutil
import time
from pathlib import Path
from typing import Literal
from urllib.parse import quote

from dotenv import load_dotenv
from fastapi import FastAPI, HTTPException
from fastapi.concurrency import run_in_threadpool
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse
from pydantic import BaseModel, Field
from starlette.background import BackgroundTask

from downloader import DownloaderError, download_media, extract_info, is_ffmpeg_available

load_dotenv()

BASE_DIR = Path(__file__).resolve().parent
TEMP_DIR = BASE_DIR / "tmp_downloads"
TEMP_TTL_SECONDS = int(os.getenv("TEMP_TTL_SECONDS", "1800"))

raw_origins = os.getenv("ALLOWED_ORIGINS", "*").strip()
ALLOWED_ORIGINS = ["*"] if raw_origins == "*" else [o.strip() for o in raw_origins.split(",") if o.strip()]


def cleanup_path(path: Path) -> None:
    """حذف مجلد التحميل المؤقت بعد إرسال الملف للمستخدم."""
    with contextlib.suppress(Exception):
        if path.is_dir():
            shutil.rmtree(path, ignore_errors=True)
        elif path.exists():
            path.unlink(missing_ok=True)


def cleanup_expired_temp_dirs(max_age_seconds: int = TEMP_TTL_SECONDS) -> int:
    """تنظيف أي مجلدات مؤقتة مهجورة تجاوز عمرها المدة المحددة."""
    if not TEMP_DIR.exists():
        return 0
    removed = 0
    now = time.time()
    for item in TEMP_DIR.iterdir():
        try:
            age = now - item.stat().st_mtime
            if age >= max_age_seconds:
                cleanup_path(item)
                removed += 1
        except Exception:
            continue
    return removed


async def periodic_cleanup_loop() -> None:
    while True:
        await asyncio.sleep(300)
        cleanup_expired_temp_dirs()


@contextlib.asynccontextmanager
async def lifespan(_: FastAPI):
    TEMP_DIR.mkdir(parents=True, exist_ok=True)
    cleanup_expired_temp_dirs(max_age_seconds=0)
    task = asyncio.create_task(periodic_cleanup_loop())
    try:
        yield
    finally:
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task
        cleanup_expired_temp_dirs(max_age_seconds=0)


app = FastAPI(
    title="BlackHole Downloader API",
    description="واجهة برمجية لتحميل الفيديوهات والموسيقى من YouTube وTikTok وInstagram وFacebook وX باستخدام yt-dlp وffmpeg.",
    version="1.0.0",
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=ALLOWED_ORIGINS,
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
    expose_headers=["Content-Disposition", "Content-Length", "X-File-Name", "X-Media-Title"],
)


class InfoRequest(BaseModel):
    url: str = Field(..., min_length=1, description="رابط الفيديو أو المقطع الصوتي")


class DownloadRequest(BaseModel):
    url: str = Field(..., min_length=1, description="رابط الفيديو أو المقطع الصوتي")
    type: Literal["video", "audio"] = Field(default="video", description="نوع التحميل: video أو audio")
    quality: str | None = Field(default="720p", description="الجودة المطلوبة مثل 1080p أو 720p أو 192kbps")


@app.exception_handler(DownloaderError)
async def downloader_error_handler(_, exc: DownloaderError) -> JSONResponse:
    return JSONResponse(status_code=exc.status_code, content={"detail": exc.message})


@app.get("/")
async def root() -> dict:
    return {
        "name": "BlackHole Downloader API",
        "status": "online",
        "ffmpeg_available": is_ffmpeg_available(),
    }


@app.get("/api/health")
async def health() -> dict:
    return {
        "status": "ok",
        "ffmpeg_available": is_ffmpeg_available(),
    }


@app.post("/api/info")
async def get_media_info(payload: InfoRequest) -> dict:
    return await run_in_threadpool(extract_info, payload.url)


@app.post("/api/download")
async def download_media_endpoint(payload: DownloadRequest) -> FileResponse:
    result = await run_in_threadpool(
        download_media,
        payload.url,
        payload.type,
        payload.quality,
        TEMP_DIR,
    )

    if not result.file_path.exists():
        cleanup_path(result.job_dir)
        raise HTTPException(status_code=500, detail="تعذّر العثور على الملف بعد التحميل.")

    encoded_name = quote(result.filename, safe="")
    ascii_fallback = result.filename.encode("ascii", "ignore").decode("ascii").strip()
    if not ascii_fallback or ascii_fallback.startswith("."):
        ext = result.file_path.suffix or (".mp4" if payload.type == "video" else ".mp3")
        ascii_fallback = f"blackhole-media{ext}"

    headers = {
        "Content-Disposition": f"attachment; filename=\"{ascii_fallback}\"; filename*=UTF-8''{encoded_name}",
        "X-File-Name": encoded_name,
        "X-Media-Title": quote(result.title, safe=""),
        "Cache-Control": "no-store",
    }

    return FileResponse(
        path=str(result.file_path),
        media_type=result.media_type,
        headers=headers,
        background=BackgroundTask(cleanup_path, result.job_dir),
    )


if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8000"))
    uvicorn.run("main:app", host="0.0.0.0", port=port, reload=True)
