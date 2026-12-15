"""On-device yt-dlp bridge used by SPADES Android workers."""
import json
import os
import time
import yt_dlp


def _resolution_tier(width, height):
    dimensions = [value for value in (int(width or 0), int(height or 0)) if value > 0]
    if not dimensions:
        return ""
    long_edge, short_edge = max(dimensions), min(dimensions)
    if long_edge >= 7600 or short_edge >= 4300:
        return "8K"
    if long_edge >= 6000 or short_edge >= 3200:
        return "6K"
    if long_edge >= 5000 or short_edge >= 2700:
        return "5K"
    if long_edge >= 3800 or short_edge >= 2100:
        return "4K"
    if 1400 <= short_edge < 1600 or (2000 <= long_edge < 2200 and short_edge >= 1000):
        return "2K"
    if short_edge >= 1000:
        return "1K"
    if short_edge >= 700:
        return "HD"
    if short_edge >= 400:
        return "SD"
    return ""


def extract(url):
    opts = {"quiet": True, "no_warnings": True, "noplaylist": True, "skip_download": True, "socket_timeout": 25}
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=False)
    if not info:
        raise ValueError("No media was found at this link.")
    formats, seen = [], set()
    for f in info.get("formats") or []:
        fmt = f.get("format_id")
        if not fmt or fmt in seen or not f.get("url"):
            continue
        seen.add(fmt)
        video_codec = str(f.get("vcodec") or "none").lower()
        audio_codec = str(f.get("acodec") or "none").lower()
        video = video_codec != "none"
        audio = audio_codec != "none"
        if not video and not audio:
            continue
        formats.append({"id": str(fmt), "height": int(f.get("height") or 0), "width": int(f.get("width") or 0), "ext": str(f.get("ext") or "mp4"),
                        "video": video, "audio": audio, "size": int(f.get("filesize") or f.get("filesize_approx") or 0),
                        "bitrate": float(f.get("abr") or f.get("tbr") or 0)})
    formats.sort(key=lambda f: (f["height"], f["bitrate"]), reverse=True)
    chosen, heights = [], set()
    for f in formats:
        if not f["video"] or f["height"] in heights:
            continue
        heights.add(f["height"])
        f["kind"] = "video"
        height = f["height"]
        tier = _resolution_tier(f["width"], height)
        quality = str(height) + "p" if height else "Original"
        f["label"] = quality + (f" ({tier})" if tier else "") + " - MP4"
        chosen.append(f)
    # Offer source audio tracks; Android presents each as MP3 and WAV output.
    audio_formats, seen_audio = [], set()
    for f in formats:
        if not f["audio"] or f["video"]:
            continue
        bitrate = int(round(f["bitrate"]))
        key = (f["ext"], bitrate)
        if key in seen_audio:
            continue
        seen_audio.add(key)
        f["kind"] = "audio"
        f["sourceFormat"] = f["id"]
        f["label"] = "Audio source · " + (str(bitrate) + " kbps" if bitrate else f["ext"].upper())
        audio_formats.append(f)
    duration = float(info.get("duration") or 0)
    if audio_formats:
        f = audio_formats[0]
        source_size = f["size"]
        for target_kbps in (320, 256, 128):
            source_kbps = float(f.get("bitrate") or 0)
            estimate = int(duration * target_kbps * 125) if duration > 0 else (
                int(source_size * target_kbps / source_kbps) if source_size > 0 and source_kbps > 0 else source_size
            )
            chosen.append({**f, "id": str(f["id"]), "sourceFormat": str(f["id"]),
                           "ext": "mp3", "targetBitrate": target_kbps,
                           "label": f"MP3 · {target_kbps} kbps", "size": estimate})
        estimate = int(duration * 44100 * 2 * 2) if duration > 0 else source_size
        chosen.append({**f, "id": str(f["id"]), "sourceFormat": str(f["id"]),
                       "ext": "wav", "targetBitrate": 0,
                       "label": "WAV · lossless", "size": estimate})
    return json.dumps({"title": info.get("title") or "Video", "thumbnail": info.get("thumbnail"),
                       "duration": info.get("duration"), "formats": chosen})


def download_part(url, format_id, output_stem, progress_path=None, hyper=False):
    os.makedirs(os.path.dirname(output_stem), exist_ok=True)
    last_write = [0.0]

    def progress_hook(data):
        if not progress_path:
            return
        status = data.get("status")
        if status == "finished":
            percent = 100
        elif status == "downloading":
            total = data.get("total_bytes") or data.get("total_bytes_estimate")
            downloaded = data.get("downloaded_bytes") or 0
            if total:
                percent = int(downloaded * 100 / total)
            else:
                fragments = data.get("fragment_count") or 0
                index = data.get("fragment_index") or 0
                if not fragments:
                    return
                percent = int(index * 100 / fragments)
        else:
            return
        now = time.monotonic()
        if percent < 100 and now - last_write[0] < 0.25:
            return
        last_write[0] = now
        temporary_path = progress_path + ".tmp"
        try:
            with open(temporary_path, "w", encoding="ascii") as progress_file:
                progress_file.write(str(max(0, min(100, percent))))
            os.replace(temporary_path, progress_path)
        except OSError:
            pass

    opts = {"quiet": True, "no_warnings": True, "noplaylist": True, "format": format_id,
            "outtmpl": output_stem + ".%(ext)s", "socket_timeout": 30, "continuedl": True, "concurrent_fragment_downloads": 8 if hyper else 4, "buffersize": 2 * 1024 * 1024 if hyper else 1024 * 1024,
            "overwrites": True, "nopart": True, "progress_hooks": [progress_hook]}
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=True)
        return ydl.prepare_filename(info)
