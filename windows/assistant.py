import asyncio
import base64
import ctypes
import datetime
import importlib
import io
import json
import mimetypes
import os
import re
import secrets
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time
import urllib.parse
import webbrowser
import zlib
import tkinter as tk
from tkinter import filedialog, messagebox, simpledialog, scrolledtext
import requests

# مكتبات اختيارية للتحكم المرئي بالماوس والتقاط الشاشة (مع بديل ctypes تلقائي)
try:
    import pyautogui
    pyautogui.FAILSAFE = True
    pyautogui.PAUSE = 0.04
    HAS_PYAUTOGUI = True
except Exception:
    pyautogui = None
    HAS_PYAUTOGUI = False

try:
    from PIL import ImageGrab
    HAS_PIL = True
except Exception:
    ImageGrab = None
    HAS_PIL = False

# مكتبة الأصوات العصبية اليمنية (ar-YE-SalehNeural ذكر / ar-YE-MaryamNeural أنثى)
try:
    import edge_tts
    HAS_EDGE_TTS = True
except Exception:
    edge_tts = None
    HAS_EDGE_TTS = False

BASE = os.path.dirname(sys.executable if getattr(sys, "frozen", False) else os.path.abspath(__file__))
CFG = os.path.join(BASE, "config.json")
CMDS = os.path.join(BASE, "commands.json")
CHAT_FILE = os.path.join(BASE, "chat_history.json")
MEMORY_MAX_STORED = 40
MEMORY_SEND_COUNT = 8
VISION_MEMORY_SEND_COUNT = 4
VISION_MAX_WIDTH = 1024
UNDO_DIR = os.path.join(os.path.expanduser("~"), ".ai_assistant_undo")
SHARED_DIR = os.path.join(os.path.expanduser("~"), "AssistantShared", "Received")
MAX_UPLOAD_BYTES = 500 * 1024 * 1024  # 500 MB safety limit
CHUNK_SIZE = 65536
API = "https://api.unorouter.com/v1"
MODEL_CACHE_TTL = 1800  # 30 دقيقة كاش للنماذج لسرعة استجابة فورية

# أصوات يمنية أصلية من Microsoft Edge Neural TTS
YEMENI_VOICES = {
    "male": "ar-YE-SalehNeural",    # صالح (صوت يمني رجالي)
    "female": "ar-YE-MaryamNeural", # مريم (صوت يمني نسائي)
}

# لهجات التعرف على الكلام
DIALECTS = {
    "يمني (ar-YE)": "ar-YE",
    "خليجي/سعودي (ar-SA)": "ar-SA",
    "مصري (ar-EG)": "ar-EG",
    "شامي (ar-JO)": "ar-JO",
    "فصحى / عام (ar)": "ar",
}

# ضع مفاتيحك في config.json تحت "api_keys": ["مفتاح1", "مفتاح2"] أو "api_key"، أو عبر متغيرات البيئة UNOROUTER_API_KEYS / UNOROUTER_API_KEY
ENV_KEYS = [
    k.strip()
    for k in (
        os.environ.get("UNOROUTER_API_KEY", ""),
        *os.environ.get("UNOROUTER_API_KEYS", "").split(","),
    )
    if k.strip()
]

# جلسة HTTP دائمة لتقليل زمن الاتصال في كل طلب
HTTP = requests.Session()
_models_cache = {"text": [], "vision": [], "ts": 0.0}
_key_cooldown = {}  # {api_key: (resume_timestamp, reason_ar)}
_key_state_lock = threading.Lock()
_last_handled_cmd = {"text": "", "ts": 0.0}

PROMPT = """أنت مساعد ذكي يمني يتحكم بويندوز 10 مرئياً أمام المستخدم (تحريك الماوس، التظليل، النسخ، التركيز على النوافذ، والنظر إلى الشاشة).
مهم جداً:
1. افهم جميع اللهجات العربية بطلاقة (اليمنية مثل: أشتي/ذلحين/دحين/فك/بطل/كنسل، الخليجية مثل: أبي/أبغى/الحين، المصرية مثل: عايز/دلوقتي/شغل، الشامية مثل: بدي/هلق/افتحلي، العراقية مثل: أريد/هسه، المغاربية والفصحى).
2. اجعل قيمة "reply" دائماً قصيرة وطبيعية وبلهجة يمنية بيضاء لطيفة ومفهومة (مثل: "تمام دحين بأفتح لك المتصفح"، "أبشر خلصت نقلت الملف"، "خلاص رجّعت كل شي زي ما كان").
3. اعتمد بالكامل على سجل المحادثة السابق (الرسائل ونتائج التنفيذ) مثل شات جي بي تي؛ لا تطلب من المستخدم إعادة الشرح، وافهم الإشارات مثل "هذا/هاذي/كمل/أصلحه/جرب الثاني/رجعه/ماذا ظهر" مباشرة من السياق السابق.
4. لا تستخدم CMD إطلاقاً للأوامر المتعلقة بالنوافذ المفتوحة أو تحديد/نسخ النصوص أو الضغط على أزرار الشاشة. استخدم إجراءات GUI المرئية أدناه!
رد بكائن JSON فقط دون أي نص آخر:
{
  "action": "open|url|search|cmd|script|custom|move|copy|rename|mkdir|delete|write_file|undo|focus_window|copy_line|copy_all|gui_steps|look_screen|chat",
  "value": "...",
  "dest": "...",
  "line": 1,
  "content": "...",
  "steps": [],
  "reply": "رد قصير باللهجة اليمنية"
}
- copy_line: التركيز على نافذة (value مثل notepad أو المفكرة)، تحريك الماوس للسطر (line رقم السطر، أو -1 للأخير)، تظليله مرئياً، ونسخه.
- copy_all: التركيز على نافذة وتظليل كل النص ونسخه.
- focus_window: إحضار نافذة مفتوحة للأمام (value: اسم أو جزء من العنوان).
- look_screen: التقاط صورة حية للشاشة والنظر إليها لتنفيذ طلب يعتمد على ما هو معروض على الشاشة (value: سؤال أو طلب المستخدم).
- gui_steps: خطوات مرئية متتابعة في steps:
  {"op":"move","x":500,"y":300} (إحداثيات مطبّعة 0..1000)
  {"op":"click","x":500,"y":300,"button":"left|right|double"}
  {"op":"drag","x":200,"y":300,"x2":700,"y2":300}
  {"op":"hotkey","keys":["ctrl","c"]}
  {"op":"type","text":"..."}
  {"op":"scroll","amount":-3}
  {"op":"wait","sec":0.3}
- move / copy / rename / mkdir / delete / write_file / undo: عمليات ملفات قابلة للتراجع.
- cmd: فقط لأوامر سطر الأوامر الفعلية عند الضرورة القصوى.
الأوامر المحفوظة: """

VISION_PROMPT = """أنت مساعد يمني يرى صورة شاشة ويندوز 10 حقيقية أمامه.
الإحداثيات يجب أن تكون مطبّعة من 0 إلى 1000 (x=0 يسار، x=1000 يمين، y=0 أعلى، y=1000 أسفل).
إذا طلب المستخدم النقر أو التظليل أو النسخ أو تحريك الماوس نحو عنصر تراه في الصورة، أرجع JSON يحتوي steps دقيقة مع رد قصير باللهجة اليمنية اللطيفة:
{
  "action": "gui_steps|chat",
  "steps": [
    {"op":"move","x":...,"y":...},
    {"op":"click","x":...,"y":...,"button":"left"},
    {"op":"drag","x":...,"y":...,"x2":...,"y2":...},
    {"op":"hotkey","keys":["ctrl","c"]}
  ],
  "reply": "وصف قصير باللهجة اليمنية لما تراه وما ستفعله"
}
رد بكائن JSON فقط دون أي نص آخر."""


def load(path, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def save(path, data):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)


_raw_mem = load(CHAT_FILE, [])
chat_memory = [
    {"role": m["role"], "content": str(m["content"])}
    for m in (_raw_mem if isinstance(_raw_mem, list) else [])
    if isinstance(m, dict) and m.get("role") in ("user", "assistant") and m.get("content")
][-MEMORY_MAX_STORED:]
chat_memory_lock = threading.Lock()


def remember_turn(role, content):
    """يحفظ رسائل المحادثة ونتائج التنفيذ في ذاكرة دائمة تشبه ChatGPT"""
    txt = str(content or "").strip()
    if not txt or role not in ("user", "assistant"):
        return
    txt = txt[:450]
    with chat_memory_lock:
        # تجنب تكرار نفس النتيجة المتتالية
        if chat_memory and chat_memory[-1]["role"] == role and chat_memory[-1]["content"] == txt:
            return
        chat_memory.append({"role": role, "content": txt})
        if len(chat_memory) > MEMORY_MAX_STORED:
            del chat_memory[:-MEMORY_MAX_STORED]
        try:
            save(CHAT_FILE, chat_memory)
        except OSError:
            pass


def get_memory_snapshot(limit=None):
    if limit is None:
        try:
            limit = max(2, min(20, int(config.get("memory_send_count", MEMORY_SEND_COUNT))))
        except Exception:
            limit = MEMORY_SEND_COUNT
    with chat_memory_lock:
        return [dict(m) for m in chat_memory[-limit:]]


def clear_chat_memory():
    with chat_memory_lock:
        chat_memory.clear()
        try:
            save(CHAT_FILE, [])
        except OSError:
            pass
    log("🧹 بدأت محادثة جديدة — تم مسح ذاكرة السياق السابقة.", "info")
    speak_async("تمام، بدأنا محادثة جديدة ونسيت الكلام اللي قبل.")


DEFAULTS = {
    "وصل الهاتف": "@phone",
    "افتح المتصفح": 'start "" https://www.google.com',
    "افتح متصفحي": 'start "" https://www.google.com',
    "افتح يوتيوب": 'start "" https://www.youtube.com',
    "افتح المفكرة": "start notepad",
    "افتح الحاسبة": "start calc",
    "افتح موجه الاوامر": "start cmd",
    "افتح cmd": "start cmd",
    "افتح الملفات": "start explorer",
    "افتح الرسام": "start mspaint",
    "افتح الاعدادات": "start ms-settings:",
    "افتح مدير المهام": "start taskmgr",
    "افتح لوحة التحكم": "start control",
}

config = load(CFG, {})
config.setdefault("model", "")
config.setdefault("vision_model", "")
config.setdefault("tts_enabled", True)
config.setdefault("tts_gender", "male")   # "male" (صالح) or "female" (مريم)
config.setdefault("stt_dialect", "ar-YE") # الافتراضي: يمني
commands = load(CMDS, {})
for k, v in DEFAULTS.items():
    commands.setdefault(k, v)

BG, CARD, FG, BLUE = "#0f172a", "#1e293b", "#e2e8f0", "#3b82f6"
GREEN, RED, YELLOW, AMBER = "#22c55e", "#ef4444", "#eab308", "#b45309"
DANGER = r"\b(del|erase|rmdir|rd|format|shutdown|diskpart|reg\s+delete|remove-item|rm)\b"
TITLE = "AI-CMD"

listening = False
listener = None
history = []
failed = {"count": 0}
undo_stack = []

# حالة المجيب الصوتي اليمني (لمنع تداخل المايك مع صوت السماعة)
tts_lock = threading.Lock()
tts_speaking = False
tts_btn = None
gender_btn = None
_last_ai_reply_ts = 0.0
_tts_warned_edge = False
_tts_warned_sapi = False


def clean_speech_text(text):
    """ينظف الرموز والمسارات الطويلة قبل قراءتها صوتياً"""
    t = str(text or "")
    t = re.sub(r"^\s*(?:المساعد|الرد)\s*:\s*", "", t)
    t = re.sub(r"[✔✖↩🎤📱💻📋📎🖼🎬🎵📄👁⚡●▮⚠🔊🔇👨👩]+", " ", t)
    t = re.sub(r"https?://\S+", "الرابط", t)
    t = re.sub(r"[A-Za-z]:\\[^\s]+", "الملف", t)
    t = re.sub(r"\s+", " ", t).strip()
    return t[:420]


def _get_short_path_windows(path):
    """يحوّل المسار إلى صيغة 8.3 القصيرة ASCII لتفادي فشل winmm مع المسارات العربية"""
    if os.name != "nt":
        return path
    try:
        buf = ctypes.create_unicode_buffer(512)
        res = ctypes.windll.kernel32.GetShortPathNameW(path, buf, len(buf))
        if res > 0 and buf.value:
            return buf.value
    except Exception:
        pass
    return path


def _play_mp3_mediaplayer(path):
    """بديل موثوق لتشغيل MP3 على ويندوز عبر PresentationCore MediaPlayer"""
    safe_path = path.replace("'", "''")
    ps = (
        "Add-Type -AssemblyName PresentationCore; "
        "$p = New-Object System.Windows.Media.MediaPlayer; "
        f"$p.Open([Uri]'{safe_path}'); "
        "$t = 0; while (-not $p.NaturalDuration.HasTimeSpan -and $t -lt 30) { Start-Sleep -Milliseconds 100; $t++ }; "
        "$p.Play(); "
        "if ($p.NaturalDuration.HasTimeSpan) { "
        "$ms = [int]$p.NaturalDuration.TimeSpan.TotalMilliseconds + 250; "
        "if ($ms -gt 30000) { $ms = 30000 }; "
        "Start-Sleep -Milliseconds $ms "
        "} else { Start-Sleep -Seconds 3 }; "
        "$p.Close()"
    )
    proc = subprocess.run(
        ["powershell", "-NoProfile", "-STA", "-Command", ps],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        timeout=35,
    )
    if proc.returncode != 0:
        err = proc.stderr.decode("utf-8", errors="ignore").strip()
        raise RuntimeError(err or f"MediaPlayer exit {proc.returncode}")


def _play_mp3_windows(path):
    """يشغّل ملف MP3 على ويندوز عبر winmm.dll مع بديل تلقائي MediaPlayer إذا تعذر winmm"""
    winmm = ctypes.windll.winmm
    short_path = _get_short_path_windows(path)
    alias = f"eslamai_{os.getpid()}_{int(time.time() * 1000)}"
    rc_open = winmm.mciSendStringW(f'open "{short_path}" type mpegvideo alias {alias}', None, 0, None)
    if rc_open != 0:
        return _play_mp3_mediaplayer(path)
    try:
        rc_play = winmm.mciSendStringW(f"play {alias} wait", None, 0, None)
        if rc_play != 0:
            winmm.mciSendStringW(f"close {alias}", None, 0, None)
            return _play_mp3_mediaplayer(path)
    finally:
        winmm.mciSendStringW(f"close {alias}", None, 0, None)


def _speak_sapi_fallback(text, gender):
    """بديل Windows SAPI — يختار صوتاً عربياً فعلياً فقط حتى لا يصمت مع الأصوات الإنجليزية"""
    global _tts_warned_sapi
    if os.name != "nt":
        return False
    hint = "Female" if gender == "female" else "Male"
    safe = text.replace("'", "''")
    ps = (
        "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; "
        "Add-Type -AssemblyName System.Speech; "
        "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
        "$ar = $s.GetInstalledVoices() | Where-Object { $_.Enabled -and $_.VoiceInfo.Culture.Name -like 'ar*' }; "
        "if (-not $ar) { Write-Output 'NO_AR_VOICE'; exit 2 }; "
        f"$pick = $ar | Where-Object {{ $_.VoiceInfo.Gender -eq '{hint}' }} | Select-Object -First 1; "
        "if (-not $pick) { $pick = $ar | Select-Object -First 1 }; "
        "$s.SelectVoice($pick.VoiceInfo.Name); "
        f"$s.Speak('{safe}'); "
        "Write-Output 'OK'"
    )
    proc = subprocess.run(
        ["powershell", "-NoProfile", "-Command", ps],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        timeout=25,
    )
    out = proc.stdout.decode("utf-8", errors="ignore").strip()
    if proc.returncode == 0 and "OK" in out:
        return True
    if not _tts_warned_sapi:
        _tts_warned_sapi = True
        root.after(
            0,
            log,
            f'⚠ لا يوجد صوت عربي مثبت في ويندوز — اضغط زر «📥 تثبيت الصوت» أو شغّل: "{sys.executable}" -m pip install edge-tts',
            "info",
        )
    return False


def _try_load_edge_tts():
    """يعيد محاولة تحميل edge-tts تلقائياً دون الحاجة لإعادة تشغيل السكربت"""
    global edge_tts, HAS_EDGE_TTS
    if HAS_EDGE_TTS and edge_tts is not None:
        return True
    try:
        importlib.invalidate_caches()
        mod = importlib.import_module("edge_tts")
        edge_tts = mod
        HAS_EDGE_TTS = True
        return True
    except Exception:
        return False


def install_edge_tts_now():
    """يثبّت edge-tts داخل نفس نسخة بايثون الحالية تماماً ثم يفعّل الصوت فوراً"""
    if _try_load_edge_tts():
        log("✔ مكتبة edge-tts مثبتة وجاهزة بالفعل!", "ok")
        test_tts()
        return

    log(f'⏳ جار تثبيت edge-tts داخل نسخة بايثون الحالية ({sys.executable})…', "info")
    status("جار تثبيت الصوت اليمني…", YELLOW)

    def work():
        try:
            proc = subprocess.run(
                [sys.executable, "-m", "pip", "install", "--upgrade", "edge-tts"],
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
                timeout=180,
            )
            out = proc.stdout.decode("utf-8", errors="ignore").strip()
            if proc.returncode == 0 and _try_load_edge_tts():
                def done():
                    log("✔ تم تثبيت edge-tts وتفعيل الصوت اليمني الطبيعي بنجاح!", "ok")
                    status("الصوت اليمني جاهز", GREEN)
                    if install_tts_btn is not None:
                        install_tts_btn.pack_forget()
                    speak_async("أبشر، تم تثبيت الصوت اليمني وصرت جاهز للرد عليك.", force=True)
                root.after(0, done)
            else:
                tail = "\n".join(out.splitlines()[-4:]) if out else f"رمز الخطأ {proc.returncode}"
                root.after(0, fail, f"تعذر تثبيت edge-tts: {tail}")
        except Exception as e:
            root.after(0, fail, f"تعذر تثبيت edge-tts: {e}")

    threading.Thread(target=work, daemon=True).start()


install_tts_btn = None


def speak_async(text, force=False, is_ai_reply=False):
    """ينطق الرد باللهجة اليمنية (ذكر: صالح ar-YE-SalehNeural / أنثى: مريم ar-YE-MaryamNeural)"""
    global _last_ai_reply_ts
    if not force and not config.get("tts_enabled", True):
        return
    msg = clean_speech_text(text)
    if not msg:
        return
    if is_ai_reply:
        _last_ai_reply_ts = time.time()

    def work():
        global tts_speaking, _tts_warned_edge
        with tts_lock:
            tts_speaking = True
            gender = config.get("tts_gender", "male")
            voice = YEMENI_VOICES.get(gender, YEMENI_VOICES["male"])
            tmp_mp3 = None
            try:
                if _try_load_edge_tts() and os.name == "nt":
                    tmp_mp3 = os.path.join(
                        tempfile.gettempdir(),
                        f"eslamai_tts_{os.getpid()}_{int(time.time() * 1000)}.mp3",
                    )

                    async def _synth():
                        comm = edge_tts.Communicate(msg, voice=voice, rate="+4%")
                        await comm.save(tmp_mp3)

                    asyncio.run(_synth())
                    if not os.path.isfile(tmp_mp3) or os.path.getsize(tmp_mp3) == 0:
                        raise RuntimeError("ملف الصوت الناتج فارغ")
                    _play_mp3_windows(tmp_mp3)
                else:
                    if not HAS_EDGE_TTS and not _tts_warned_edge:
                        _tts_warned_edge = True
                        root.after(
                            0,
                            log,
                            f'⚠ مكتبة edge-tts غير مثبتة في هذه النسخة من بايثون — اضغط زر «📥 تثبيت الصوت» بالأعلى أو نفّذ: "{sys.executable}" -m pip install edge-tts',
                            "info",
                        )
                    _speak_sapi_fallback(msg, gender)
            except Exception as e:
                root.after(0, log, f"⚠ تعذر تشغيل الصوت اليمني ({e}) — جار تجربة البديل…", "info")
                try:
                    _speak_sapi_fallback(msg, gender)
                except Exception as e2:
                    root.after(0, log, f"⚠ تعذر تشغيل الصوت البديل: {e2}", "info")
            finally:
                if tmp_mp3 and os.path.exists(tmp_mp3):
                    try:
                        os.remove(tmp_mp3)
                    except OSError:
                        pass
                # مهلة صغيرة حتى لا يلتقط المايك صدى آخر كلمة
                time.sleep(0.35)
                tts_speaking = False

    threading.Thread(target=work, daemon=True).start()


def toggle_tts():
    config["tts_enabled"] = not config.get("tts_enabled", True)
    save(CFG, config)
    refresh_voice_controls()
    if config["tts_enabled"]:
        log("🔊 تم تشغيل المجيب الصوتي اليمني", "ok")
        speak_async("تمام، شغّلت لك المجيب الصوتي. أبشر بأي أمر.", force=True)
    else:
        log("🔇 تم إيقاف المجيب الصوتي", "info")


def toggle_tts_gender():
    new_g = "female" if config.get("tts_gender", "male") == "male" else "male"
    config["tts_gender"] = new_g
    save(CFG, config)
    refresh_voice_controls()
    if new_g == "female":
        log("👩 تم اختيار الصوت اليمني الأنثوي (مريم)", "ok")
        speak_async("أهلاً بك، أنا مريم. دحين بأرد عليك بصوت يمني.", force=True)
    else:
        log("👨 تم اختيار الصوت اليمني الذكوري (صالح)", "ok")
        speak_async("حياك الله، أنا صالح. دحين بأرد عليك بصوت يمني.", force=True)


def test_tts():
    _try_load_edge_tts()
    fem = config.get("tts_gender", "male") == "female"
    engine = "edge-tts (يمني عصبي)" if HAS_EDGE_TTS else "Windows SAPI البديل"
    log(f"🔊 اختبار الصوت ({'مريم' if fem else 'صالح'}) عبر: {engine}", "info")
    if HAS_EDGE_TTS and install_tts_btn is not None:
        install_tts_btn.pack_forget()
    msg = (
        "حياك الله، أنا مريم وصوتي شغّال تمام."
        if fem
        else "حياك الله، أنا صالح وصوتي شغّال تمام."
    )
    speak_async(msg, force=True)


def set_stt_dialect(label):
    code = DIALECTS.get(label, "ar-YE")
    config["stt_dialect"] = code
    save(CFG, config)
    log(f"🗣 تم ضبط لهجة الاستماع على: {label}", "info")


def refresh_voice_controls():
    if tts_btn is not None:
        on = config.get("tts_enabled", True)
        tts_btn.config(
            text="🔊 الصوت: مفعّل" if on else "🔇 الصوت: متوقف",
            bg="#059669" if on else "#475569",
        )
    if gender_btn is not None:
        fem = config.get("tts_gender", "male") == "female"
        gender_btn.config(
            text="👩 أنثى (مريم)" if fem else "👨 ذكر (صالح)",
            bg="#9333ea" if fem else "#2563eb",
        )


def yemeni_start(kind, target=""):
    """رد صوتي أولي قبل بدء التنفيذ"""
    if kind == "open":
        return f"تمام، دحين بأفتح لك {target}"
    if kind == "copy_line":
        return f"حاضر، دحين بأحرك الماوس لـ {target} وأظلل السطر وأنسخه"
    if kind == "copy_all":
        return f"أبشر، دحين بأظلل كل النص في {target} وأنسخه لك"
    if kind == "undo":
        return "تمام، دحين بألغي آخر أمر وأرجّع كل شي زي ما كان"
    if kind == "look":
        return "حاضر، دحين بأطالع الشاشة وأشوف إيش فيها"
    if kind == "search":
        return f"تمام، دحين بأبحث لك عن {target}"
    return f"أبشر، دحين بأنفذ لك {target}" if target else "تمام، دحين بأنفذ طلبك"


def yemeni_done_from_msg(msg):
    """يحول رسالة النجاح إلى رد صوتي يمني مختصر وطبيعي"""
    t = str(msg or "")
    if "تم التراجع" in t or "استرجاع" in t:
        return "خلاص، رجّعت لك كل شي زي ما كان."
    if "أُرسل للتشغيل:" in t or "فُتح:" in t or "فُتح المتصفح" in t:
        name = t.split(":", 1)[1].strip() if ":" in t else "البرنامج"
        return f"خلاص، فتحت لك {name}."
    if "تم تظليل ونسخ" in t:
        return "تم، ظللت ونسخت لك الكلام وحطيته في الحافظة."
    if "تم النقل" in t:
        return "خلاص، نقلت لك الملف للمكان الجديد."
    if "تم النسخ" in t:
        return "تم، نسخت لك الملف."
    if "تم حذف" in t:
        return "خلاص، حذفت الملف بشكل آمن وتقدر ترجّعه بأي وقت."
    if "تم إظهار النافذة" in t:
        return "تمام، جبت لك النافذة قدّامك."
    return clean_speech_text(t)

# ============================================================
# التحكم المرئي بالماوس والكيبورد والنوافذ + رؤية الشاشة
# ============================================================

WINDOW_ALIASES = {
    "المفكرة": ("notepad", "مفكرة", "المفكرة"),
    "المفكره": ("notepad", "مفكرة", "المفكرة"),
    "مفكرة": ("notepad", "مفكرة", "المفكرة"),
    "مفكره": ("notepad", "مفكرة", "المفكرة"),
    "نوت باد": ("notepad", "مفكرة"),
    "notepad": ("notepad", "مفكرة"),
    "المتصفح": ("chrome", "edge", "firefox", "brave", "opera"),
    "متصفح": ("chrome", "edge", "firefox", "brave", "opera"),
    "كروم": ("chrome",),
    "ايدج": ("edge",),
    "ملفات": ("explorer", "file explorer", "مستكشف"),
    "المستندات": ("documents", "المستندات", "explorer"),
    "في اس كود": ("visual studio code", "vscode", "code"),
    "كود": ("visual studio code", "code"),
    "وورد": ("word", "winword", "wordpad"),
    "رسام": ("paint", "mspaint"),
}

ARABIC_ORDINALS = {
    "اول": 1, "الأول": 1, "الاول": 1, "1": 1,
    "ثاني": 2, "الثاني": 2, "2": 2,
    "ثالث": 3, "الثالث": 3, "3": 3,
    "رابع": 4, "الرابع": 4, "4": 4,
    "خامس": 5, "الخامس": 5, "5": 5,
    "سادس": 6, "السادس": 6, "6": 6,
    "سابع": 7, "السابع": 7, "7": 7,
    "ثامن": 8, "الثامن": 8, "8": 8,
    "تاسع": 9, "التاسع": 9, "9": 9,
    "عاشر": 10, "العاشر": 10, "10": 10,
    "اخير": -1, "الأخير": -1, "الاخير": -1,
}

# أكواد المفاتيح الاحتياطية لـ ctypes إذا لم يُثبّت pyautogui
VK_MAP = {
    "ctrl": 0x11, "control": 0x11,
    "shift": 0x10,
    "alt": 0x12,
    "home": 0x24,
    "end": 0x23,
    "up": 0x26,
    "down": 0x28,
    "left": 0x25,
    "right": 0x27,
    "enter": 0x0D, "return": 0x0D,
    "esc": 0x1B, "escape": 0x1B,
    "tab": 0x09,
    "space": 0x20,
    "backspace": 0x08,
    "delete": 0x2E, "del": 0x2E,
    "f4": 0x73,
    "a": 0x41, "c": 0x43, "v": 0x56, "x": 0x58, "z": 0x5A, "s": 0x53,
}


class RECT(ctypes.Structure):
    _fields_ = [
        ("left", ctypes.c_long),
        ("top", ctypes.c_long),
        ("right", ctypes.c_long),
        ("bottom", ctypes.c_long),
    ]


def screen_size():
    if HAS_PYAUTOGUI:
        s = pyautogui.size()
        return int(s.width), int(s.height)
    if os.name == "nt":
        u = ctypes.windll.user32
        return int(u.GetSystemMetrics(0)), int(u.GetSystemMetrics(1))
    return 1920, 1080


def norm_to_px(x, y):
    """يحوّل إحداثيات 0..1000 المطبّعة إلى بكسلات الشاشة الفعلية"""
    w, h = screen_size()
    fx = float(x)
    fy = float(y)
    if 0 <= fx <= 1000 and 0 <= fy <= 1000:
        return int(round(fx * w / 1000.0)), int(round(fy * h / 1000.0))
    return int(round(fx)), int(round(fy))


def move_mouse_smooth(x, y, duration=0.45):
    """يحرّك مؤشر الماوس الفعلي بنعومة أمام عين المستخدم"""
    tx, ty = int(x), int(y)
    if HAS_PYAUTOGUI:
        pyautogui.moveTo(tx, ty, duration=duration, tween=pyautogui.easeOutQuad)
        return
    if os.name != "nt":
        return
    u = ctypes.windll.user32

    class POINT(ctypes.Structure):
        _fields_ = [("x", ctypes.c_long), ("y", ctypes.c_long)]

    pt = POINT()
    u.GetCursorPos(ctypes.byref(pt))
    sx, sy = pt.x, pt.y
    steps = max(12, int(duration * 60))
    for i in range(1, steps + 1):
        t = i / steps
        # easeOutQuad
        e = 1 - (1 - t) * (1 - t)
        u.SetCursorPos(int(sx + (tx - sx) * e), int(sy + (ty - sy) * e))
        time.sleep(duration / steps)


def click_mouse_at(x, y, button_name="left", duration=0.35):
    move_mouse_smooth(x, y, duration=duration)
    if HAS_PYAUTOGUI:
        if button_name == "double":
            pyautogui.doubleClick(x, y)
        elif button_name == "right":
            pyautogui.rightClick(x, y)
        else:
            pyautogui.click(x, y)
        return
    if os.name != "nt":
        return
    u = ctypes.windll.user32
    if button_name == "right":
        u.mouse_event(0x0008, 0, 0, 0, 0)
        time.sleep(0.03)
        u.mouse_event(0x0010, 0, 0, 0, 0)
    elif button_name == "double":
        for _ in range(2):
            u.mouse_event(0x0002, 0, 0, 0, 0)
            time.sleep(0.02)
            u.mouse_event(0x0004, 0, 0, 0, 0)
            time.sleep(0.06)
    else:
        u.mouse_event(0x0002, 0, 0, 0, 0)
        time.sleep(0.03)
        u.mouse_event(0x0004, 0, 0, 0, 0)


def drag_mouse_smooth(x1, y1, x2, y2, duration=0.55):
    move_mouse_smooth(x1, y1, duration=0.3)
    if HAS_PYAUTOGUI:
        pyautogui.mouseDown(button="left")
        pyautogui.moveTo(int(x2), int(y2), duration=duration, tween=pyautogui.easeOutQuad)
        pyautogui.mouseUp(button="left")
        return
    if os.name != "nt":
        return
    u = ctypes.windll.user32
    u.mouse_event(0x0002, 0, 0, 0, 0)
    time.sleep(0.05)
    move_mouse_smooth(x2, y2, duration=duration)
    time.sleep(0.05)
    u.mouse_event(0x0004, 0, 0, 0, 0)


def send_hotkey(*keys):
    if not keys:
        return
    clean = [str(k).strip().lower() for k in keys if str(k).strip()]
    if HAS_PYAUTOGUI:
        pyautogui.hotkey(*clean)
        return
    if os.name != "nt":
        return
    u = ctypes.windll.user32
    codes = [VK_MAP.get(k) for k in clean]
    if any(c is None for c in codes):
        return
    for c in codes:
        u.keybd_event(c, 0, 0, 0)
        time.sleep(0.02)
    for c in reversed(codes):
        u.keybd_event(c, 0, 0x0002, 0)
        time.sleep(0.02)


def press_key(key, presses=1):
    k = str(key).strip().lower()
    for _ in range(max(1, int(presses))):
        if HAS_PYAUTOGUI:
            pyautogui.press(k)
        elif os.name == "nt" and k in VK_MAP:
            u = ctypes.windll.user32
            code = VK_MAP[k]
            u.keybd_event(code, 0, 0, 0)
            time.sleep(0.02)
            u.keybd_event(code, 0, 0x0002, 0)
        time.sleep(0.03)


def type_unicode_visible(text):
    """يكتب النص العربي أو الإنجليزي بسرعة وبشكل مرئي في النافذة النشطة"""
    try:
        root.clipboard_clear()
        root.clipboard_append(str(text))
        root.update_idletasks()
        time.sleep(0.05)
        send_hotkey("ctrl", "v")
    except Exception:
        if HAS_PYAUTOGUI:
            pyautogui.write(str(text), interval=0.02)


def get_window_rect(hwnd):
    r = RECT()
    ctypes.windll.user32.GetWindowRect(ctypes.c_void_p(hwnd), ctypes.byref(r))
    return r.left, r.top, r.right, r.bottom


def find_window(query):
    """يجد نافذة مفتوحة بالعربية أو الإنجليزية (مثل: المفكرة / notepad)"""
    if os.name != "nt":
        return None, None
    q = str(query or "").strip().lower()
    q_norm = re.sub("[أإآ]", "ا", q).replace("ة", "ه")
    candidates = [q, q_norm]
    for alias, targets in WINDOW_ALIASES.items():
        alias_n = re.sub("[أإآ]", "ا", alias).replace("ة", "ه")
        if alias_n in q_norm or q_norm in alias_n:
            candidates.extend(targets)
    all_wins = windows()
    for hwnd, title in all_wins:
        tl = title.lower()
        # استبعد نافذة المساعد نفسه حتى لا يضلل نفسه
        if "المساعد الذكي" in title or TITLE in title:
            continue
        if any(c and c in tl for c in candidates):
            return hwnd, title
    return None, None


def focus_window_hwnd(hwnd):
    if os.name != "nt" or not hwnd:
        return False
    u = ctypes.windll.user32
    SW_RESTORE = 9
    u.ShowWindow(ctypes.c_void_p(hwnd), SW_RESTORE)
    # حيلة آمنة لإجبار ويندوز على إظهار النافذة في المقدمة
    u.keybd_event(0x12, 0, 0, 0)
    u.SetForegroundWindow(ctypes.c_void_p(hwnd))
    u.keybd_event(0x12, 0, 0x0002, 0)
    time.sleep(0.22)
    return True


def read_pc_clipboard():
    try:
        return root.clipboard_get()
    except Exception:
        return ""


def gui_copy_line(window_query="المفكرة", line_num=1):
    """يحرّك الماوس فعلياً أمامك إلى النافذة، يظلل السطر المطلوب، وينسخه دون فتح CMD"""
    def work():
        hwnd, title = find_window(window_query)
        if not hwnd:
            root.after(0, fail, f"لم أجد نافذة مفتوحة باسم «{window_query}». افتحها أولاً ثم أعد الأمر.")
            return
        root.after(0, status, f"أتحرك نحو «{title}» وأظلل السطر…", YELLOW)
        focus_window_hwnd(hwnd)
        left, top, right, bottom = get_window_rect(hwnd)
        # إحداثي بداية منطقة النص داخل المفكرة/المحررات (أعلى اليسار أسفل شريط القوائم)
        tx = int(left + max(36, (right - left) * 0.14))
        ty = int(top + min(150, max(95, (bottom - top) * 0.24)))

        # تحريك الماوس مرئياً أمام المستخدم إلى منطقة النص ثم النقر
        click_mouse_at(tx, ty, "left", duration=0.45)
        time.sleep(0.1)

        if line_num == -1:
            send_hotkey("ctrl", "end")
            time.sleep(0.08)
            press_key("home")
        else:
            send_hotkey("ctrl", "home")
            time.sleep(0.08)
            if line_num > 1:
                press_key("down", presses=line_num - 1)
            press_key("home")

        time.sleep(0.08)
        # تظليل السطر بالكامل أمام عين المستخدم
        send_hotkey("shift", "end")
        time.sleep(0.25)  # توقف لحظي حتى ترى التظليل بوضوح على الشاشة
        send_hotkey("ctrl", "c")
        time.sleep(0.18)

        def report():
            copied = read_pc_clipboard()
            if copied:
                add_shared_item("clip", "pc", text=copied)
                label = "السطر الأخير" if line_num == -1 else f"السطر رقم {line_num}"
                ok(f"تم تظليل ونسخ {label} من «{title}»:\n{copied[:300]}")
            else:
                fail(f"تم الوصول إلى «{title}» لكن لم يُنسخ نص (ربما السطر فارغ).")

        root.after(0, report)

    threading.Thread(target=work, daemon=True).start()


def gui_copy_all(window_query="المفكرة"):
    def work():
        hwnd, title = find_window(window_query)
        if not hwnd:
            root.after(0, fail, f"لم أجد نافذة مفتوحة باسم «{window_query}».")
            return
        focus_window_hwnd(hwnd)
        left, top, right, bottom = get_window_rect(hwnd)
        cx, cy = int((left + right) / 2), int((top + bottom) / 2)
        click_mouse_at(cx, cy, "left", duration=0.4)
        time.sleep(0.08)
        send_hotkey("ctrl", "a")
        time.sleep(0.22)
        send_hotkey("ctrl", "c")
        time.sleep(0.18)

        def report():
            copied = read_pc_clipboard()
            if copied:
                add_shared_item("clip", "pc", text=copied)
                ok(f"تم تظليل ونسخ كل النص من «{title}» ({len(copied)} حرف)")
            else:
                fail("لم يُنسخ نص.")

        root.after(0, report)

    threading.Thread(target=work, daemon=True).start()


def run_gui_steps(steps, reply=""):
    """ينفذ سلسلة حركات ماوس/كيبورد مرئية أمام المستخدم دون فتح CMD"""
    has_reply = bool(str(reply or "").strip())
    if has_reply:
        log("المساعد: " + str(reply))
        speak_async(reply, is_ai_reply=True)

    def work():
        try:
            for st in steps:
                op = str(st.get("op", "")).lower()
                if op == "move":
                    px, py = norm_to_px(st.get("x", 500), st.get("y", 500))
                    move_mouse_smooth(px, py, duration=float(st.get("duration", 0.4)))
                elif op == "click":
                    px, py = norm_to_px(st.get("x", 500), st.get("y", 500))
                    click_mouse_at(px, py, str(st.get("button", "left")), duration=0.35)
                elif op == "drag":
                    x1, y1 = norm_to_px(st.get("x", 200), st.get("y", 300))
                    x2, y2 = norm_to_px(st.get("x2", 700), st.get("y2", 300))
                    drag_mouse_smooth(x1, y1, x2, y2, duration=float(st.get("duration", 0.55)))
                elif op == "hotkey":
                    keys = st.get("keys", [])
                    if isinstance(keys, list):
                        send_hotkey(*keys)
                elif op == "press":
                    press_key(st.get("key", ""), presses=int(st.get("presses", 1)))
                elif op == "type":
                    type_unicode_visible(st.get("text", ""))
                elif op == "scroll":
                    if HAS_PYAUTOGUI:
                        pyautogui.scroll(int(st.get("amount", -3)) * 120)
                elif op == "wait":
                    time.sleep(min(3.0, max(0.05, float(st.get("sec", 0.25)))))
                time.sleep(0.06)
            root.after(0, lambda: ok("تم تنفيذ الحركة المرئية على الشاشة", speak=not has_reply))
        except Exception as e:
            root.after(0, fail, f"تعذر تنفيذ الحركة المرئية: {e}")

    threading.Thread(target=work, daemon=True).start()


def _png_chunk(tag, data):
    crc = zlib.crc32(tag + data) & 0xFFFFFFFF
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)


def _encode_bgra_to_png_b64(bgra, width, height, max_width=1280):
    """يحوّل مصفوفة BGRA الخام إلى PNG مضغوطة Base64 باستخدام مكتبات بايثون القياسية فقط"""
    if width > max_width:
        out_w = int(max_width)
        out_h = max(1, int(height * (out_w / float(width))))
    else:
        out_w, out_h = int(width), int(height)

    x_map = [((x * width) // out_w) * 4 for x in range(out_w)]
    stride = width * 4
    raw = bytearray()
    for y in range(out_h):
        src_y = (y * height) // out_h
        row_start = src_y * stride
        raw.append(0)  # PNG filter type: None
        if out_w == width:
            row = bgra[row_start:row_start + stride]
            rgb = bytearray(out_w * 3)
            rgb[0::3] = row[2::4]
            rgb[1::3] = row[1::4]
            rgb[2::3] = row[0::4]
            raw.extend(rgb)
        else:
            for ox in x_map:
                idx = row_start + ox
                raw.append(bgra[idx + 2])  # R
                raw.append(bgra[idx + 1])  # G
                raw.append(bgra[idx])      # B

    ihdr = struct.pack(">IIBBBBB", out_w, out_h, 8, 2, 0, 0, 0)
    idat = zlib.compress(bytes(raw), level=4)
    png = b"\x89PNG\r\n\x1a\n" + _png_chunk(b"IHDR", ihdr) + _png_chunk(b"IDAT", idat) + _png_chunk(b"IEND", b"")
    return base64.b64encode(png).decode("ascii")


def _capture_screen_windows_gdi(max_width=1280):
    """يلتقط الشاشة مباشرة عبر Win32 GDI (ctypes) بدون PowerShell أو Pillow أو أي حظر من مضاد الفيروسات"""
    user32 = ctypes.windll.user32
    gdi32 = ctypes.windll.gdi32

    try:
        user32.SetProcessDPIAware()
    except Exception:
        pass

    class BITMAPINFOHEADER(ctypes.Structure):
        _fields_ = [
            ("biSize", ctypes.c_uint32),
            ("biWidth", ctypes.c_int32),
            ("biHeight", ctypes.c_int32),
            ("biPlanes", ctypes.c_uint16),
            ("biBitCount", ctypes.c_uint16),
            ("biCompression", ctypes.c_uint32),
            ("biSizeImage", ctypes.c_uint32),
            ("biXPelsPerMeter", ctypes.c_int32),
            ("biYPelsPerMeter", ctypes.c_int32),
            ("biClrUsed", ctypes.c_uint32),
            ("biClrImportant", ctypes.c_uint32),
        ]

    # تحديد أنواع المؤشرات بدقة لتجنب قطع العناوين على ويندوز 64-بت
    user32.GetDC.argtypes = [ctypes.c_void_p]
    user32.GetDC.restype = ctypes.c_void_p
    user32.ReleaseDC.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
    user32.ReleaseDC.restype = ctypes.c_int
    gdi32.CreateCompatibleDC.argtypes = [ctypes.c_void_p]
    gdi32.CreateCompatibleDC.restype = ctypes.c_void_p
    gdi32.CreateCompatibleBitmap.argtypes = [ctypes.c_void_p, ctypes.c_int, ctypes.c_int]
    gdi32.CreateCompatibleBitmap.restype = ctypes.c_void_p
    gdi32.SelectObject.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
    gdi32.SelectObject.restype = ctypes.c_void_p
    gdi32.BitBlt.argtypes = [
        ctypes.c_void_p, ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int,
        ctypes.c_void_p, ctypes.c_int, ctypes.c_int, ctypes.c_uint32,
    ]
    gdi32.BitBlt.restype = ctypes.c_int
    gdi32.GetDIBits.argtypes = [
        ctypes.c_void_p, ctypes.c_void_p, ctypes.c_uint, ctypes.c_uint,
        ctypes.c_void_p, ctypes.c_void_p, ctypes.c_uint,
    ]
    gdi32.GetDIBits.restype = ctypes.c_int
    gdi32.DeleteObject.argtypes = [ctypes.c_void_p]
    gdi32.DeleteDC.argtypes = [ctypes.c_void_p]

    width = int(user32.GetSystemMetrics(0))
    height = int(user32.GetSystemMetrics(1))
    if width <= 0 or height <= 0:
        raise RuntimeError("تعذر قراءة أبعاد الشاشة")

    src_dc = user32.GetDC(None)
    if not src_dc:
        raise RuntimeError("تعذر الوصول إلى سطح الشاشة (GetDC)")
    mem_dc = None
    bmp = None
    old_obj = None
    try:
        mem_dc = gdi32.CreateCompatibleDC(src_dc)
        bmp = gdi32.CreateCompatibleBitmap(src_dc, width, height)
        if not mem_dc or not bmp:
            raise RuntimeError("تعذر إنشاء صورة الشاشة في الذاكرة")
        old_obj = gdi32.SelectObject(mem_dc, bmp)
        srccopy = 0x00CC0020
        captureblt = 0x40000000
        if not gdi32.BitBlt(mem_dc, 0, 0, width, height, src_dc, 0, 0, srccopy | captureblt):
            if not gdi32.BitBlt(mem_dc, 0, 0, width, height, src_dc, 0, 0, srccopy):
                raise RuntimeError("فشل نسخ صورة الشاشة (BitBlt)")

        bmi = BITMAPINFOHEADER()
        bmi.biSize = ctypes.sizeof(BITMAPINFOHEADER)
        bmi.biWidth = width
        bmi.biHeight = -height  # ترتيب الصفوف من الأعلى للأسفل
        bmi.biPlanes = 1
        bmi.biBitCount = 32
        bmi.biCompression = 0  # BI_RGB

        buf_size = width * height * 4
        buf = (ctypes.c_ubyte * buf_size)()
        lines = gdi32.GetDIBits(mem_dc, bmp, 0, height, buf, ctypes.byref(bmi), 0)
        if lines != height:
            raise RuntimeError("فشل قراءة بكسلات الشاشة (GetDIBits)")

        return _encode_bgra_to_png_b64(bytes(buf), width, height, max_width=max_width)
    finally:
        if old_obj and mem_dc:
            gdi32.SelectObject(mem_dc, old_obj)
        if bmp:
            gdi32.DeleteObject(bmp)
        if mem_dc:
            gdi32.DeleteDC(mem_dc)
        user32.ReleaseDC(None, src_dc)


def capture_screen_jpeg_b64(max_width=1280, quality=72):
    """يلتقط صورة الشاشة الحالية ويضغطها دون PowerShell أو pyscreeze أو تعارض Pillow"""
    if HAS_PIL:
        try:
            img = ImageGrab.grab()
            if img.width > max_width:
                ratio = max_width / float(img.width)
                img = img.resize((max_width, int(img.height * ratio)))
            img = img.convert("RGB")
            buf = io.BytesIO()
            img.save(buf, format="JPEG", quality=quality)
            return base64.b64encode(buf.getvalue()).decode("ascii")
        except Exception:
            if os.name != "nt":
                raise
    if os.name == "nt":
        return _capture_screen_windows_gdi(max_width=max_width)
    raise RuntimeError("تعذر التقاط الشاشة على هذا النظام؛ ثبّت مكتبة pillow.")


def parse_local_gui_command(text):
    """مسار فوري (0ms بدون ذكاء اصطناعي أو CMD) لأوامر المفكرة والتظليل والنسخ والنوافذ"""
    t = re.sub("[أإآ]", "ا", text.strip().lower()).replace("ة", "ه").replace("ى", "ي")
    t = re.sub(r"^(?:ممكن|لو سمحت|من فضلك|يلا|ابغى|اريد|اريدك)\s+", "", t)

    # 1. النظر إلى الشاشة
    if re.search(r"(?:انظر|شاهد|شوف|طالع|اقرا|اوصف)\s+(?:الي\s+|علي\s+|في\s+)?(?:لل|ال)?شاشه", t) or re.search(r"ماذا\s+(?:يوجد|تري|ترى|في)\s+(?:علي|في)\s+(?:ال)?شاشه", t):
        return ("look", text)

    # 2. نسخ كل النص من نافذة مفتوحة
    m_all = re.search(r"(?:انسخ|ظلل\s+وانسخ|حدد\s+وانسخ)\s+(?:كل|جميع)\s+(?:النص|الكلام|المكتوب|اللي)?\s*(?:في|من)?\s*(.+)", t)
    if m_all:
        win = m_all.group(1).replace("المفتوحه", "").replace("المفتوح", "").strip()
        return ("copy_all", win or "المفكرة")

    # 3. نسخ/تظليل سطر معين من نافذة مفتوحة (مثل: انسخ اول سطر من المفكره المفتوحه)
    m_line = re.search(
        r"(?:انسخ|ظلل|حدد)(?:\s+لي)?(?:\s+و\s*انسخ)?\s+(?:ال)?سطر\s+(\S+)\s+(?:من|في)\s+(.+)",
        t,
    )
    if not m_line:
        m_line = re.search(
            r"(?:انسخ|ظلل|حدد)(?:\s+لي)?(?:\s+و\s*انسخ)?\s+(\S+)\s+سطر\s+(?:من|في)\s+(.+)",
            t,
        )
    if m_line:
        ord_word = m_line.group(1).strip()
        win = m_line.group(2).replace("المفتوحه", "").replace("المفتوح", "").strip()
        num = ARABIC_ORDINALS.get(ord_word)
        if num is None:
            digits = re.search(r"\d+", ord_word)
            num = int(digits.group()) if digits else 1
        return ("copy_line", win or "المفكرة", num)

    # 4. إحضار نافذة للأمام
    m_focus = re.match(r"^(?:ركز|انتقل|اعرض|اظهر)\s+(?:علي|على|الي|الى)?\s*(.+)$", t)
    if m_focus:
        win = m_focus.group(1).replace("المفتوحه", "").replace("المفتوح", "").strip()
        hwnd, _ = find_window(win)
        if hwnd:
            return ("focus", hwnd, win)

    return None


# ============================================================
# الحافظة المشتركة وتبادل الملفات والصور والفيديوهات
# ============================================================

shared_lock = threading.Lock()
shared_items = []
shared_seq = 0
shared_paths = {}
shared_win = None
shared_list_frame = None
shared_canvas = None
shared_text_box = None
shared_btn = None


def now_str():
    return datetime.datetime.now().strftime("%H:%M:%S")


def format_size(num):
    n = float(num or 0)
    for unit in ("B", "KB", "MB", "GB"):
        if n < 1024 or unit == "GB":
            return f"{n:.1f} {unit}" if unit != "B" else f"{int(n)} B"
        n /= 1024


def safe_filename(name):
    base = os.path.basename(str(name or "file.bin")).strip()
    base = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", base)
    return base or "file.bin"


def unique_dest(folder, filename):
    os.makedirs(folder, exist_ok=True)
    clean = safe_filename(filename)
    path = os.path.join(folder, clean)
    if not os.path.exists(path):
        return path, clean
    stem, ext = os.path.splitext(clean)
    counter = 1
    while True:
        cand_name = f"{stem}_{counter}{ext}"
        cand_path = os.path.join(folder, cand_name)
        if not os.path.exists(cand_path):
            return cand_path, cand_name
        counter += 1


def add_shared_item(kind, source, text="", name="", size=0, mime="", path=""):
    global shared_seq
    with shared_lock:
        shared_seq += 1
        item_id = shared_seq
        entry = {
            "id": item_id,
            "kind": kind,
            "from": source,
            "time": now_str(),
        }
        if kind == "clip":
            entry["text"] = str(text)
        else:
            entry["name"] = name
            entry["size"] = int(size)
            entry["mime"] = mime or mimetypes.guess_type(name)[0] or "application/octet-stream"
            shared_paths[item_id] = path
        shared_items.append(entry)
        if len(shared_items) > 100:
            dropped = shared_items.pop(0)
            shared_paths.pop(dropped["id"], None)
    root.after(0, refresh_shared_ui)
    return entry


def copy_to_pc_clipboard(text):
    try:
        root.clipboard_clear()
        root.clipboard_append(text)
        root.update_idletasks()
        ok("تم النسخ إلى حافظة الكمبيوتر")
    except Exception as e:
        fail(f"تعذر النسخ: {e}")


def open_local_path(path):
    try:
        if os.path.exists(path):
            if os.name == "nt":
                os.startfile(path)
            else:
                webbrowser.open("file://" + path)
        else:
            fail(f"الملف غير موجود: {path}")
    except Exception as e:
        fail(f"تعذر فتح الملف: {e}")


def send_clip_from_pc(text=None):
    if text is None and shared_text_box is not None:
        text = shared_text_box.get("1.0", "end").strip()
    text = str(text or "").strip()
    if not text:
        return fail("الحافظة فارغة — الصق نصاً أولاً")
    add_shared_item("clip", "pc", text=text)
    if shared_text_box is not None:
        shared_text_box.delete("1.0", "end")
    ok("أُضيف النص للحافظة المشتركة (يظهر الآن في الهاتف)")


def paste_pc_clipboard_and_send():
    clip = read_pc_clipboard()
    if not clip.strip():
        return fail("حافظة الكمبيوتر فارغة أو لا تحتوي نصاً")
    send_clip_from_pc(clip)


def attach_files_from_pc():
    paths = filedialog.askopenfilenames(
        parent=shared_win or root,
        title="اختر ملفات أو صوراً أو فيديوهات لإرسالها للهاتف",
    )
    if not paths:
        return
    for p in paths:
        if not os.path.isfile(p):
            continue
        name = os.path.basename(p)
        size = os.path.getsize(p)
        mime = mimetypes.guess_type(p)[0] or "application/octet-stream"
        add_shared_item("file", "pc", name=name, size=size, mime=mime, path=p)
    ok(f"تمت إتاحة {len(paths)} ملف للهاتف")


def kind_icon(mime, name):
    m = (mime or "").lower()
    if m.startswith("image/"):
        return "🖼"
    if m.startswith("video/"):
        return "🎬"
    if m.startswith("audio/"):
        return "🎵"
    return "📄"


def refresh_shared_ui():
    if shared_btn is not None:
        shared_btn.config(text=f"📋 الحافظة والملفات ({len(shared_items)})")
    if shared_list_frame is None or not shared_list_frame.winfo_exists():
        return
    for w in shared_list_frame.winfo_children():
        w.destroy()
    with shared_lock:
        snapshot = list(reversed(shared_items))
    if not snapshot:
        tk.Label(
            shared_list_frame,
            text="لا توجد عناصر بعد — الصق نصاً أو أرفق ملفاً من هنا أو من الهاتف",
            bg=BG,
            fg="#94a3b8",
            font=("Segoe UI", 10),
            pady=24,
        ).pack(fill="x")
        return
    for item in snapshot:
        card = tk.Frame(shared_list_frame, bg=CARD, padx=10, pady=8)
        card.pack(fill="x", padx=6, pady=4)
        who = "📱 من الهاتف" if item["from"] == "phone" else "💻 من الكمبيوتر"
        header = tk.Frame(card, bg=CARD)
        header.pack(fill="x")
        tk.Label(header, text=f"{who} · {item['time']}", bg=CARD, fg="#94a3b8", font=("Segoe UI", 9)).pack(side="right")

        if item["kind"] == "clip":
            preview = item["text"]
            tk.Label(
                card,
                text=preview if len(preview) <= 400 else preview[:400] + "…",
                bg=CARD,
                fg=FG,
                justify="right",
                anchor="e",
                wraplength=540,
                font=("Segoe UI", 11),
            ).pack(fill="x", pady=(6, 6))
            actions = tk.Frame(card, bg=CARD)
            actions.pack(fill="x")
            button(actions, "📋 نسخ للحافظة", lambda t=item["text"]: copy_to_pc_clipboard(t), BLUE).pack(side="right")
        else:
            icon = kind_icon(item.get("mime"), item.get("name"))
            info_txt = f"{icon} {item['name']}  ({format_size(item['size'])})"
            tk.Label(
                card,
                text=info_txt,
                bg=CARD,
                fg="#93c5fd",
                justify="right",
                anchor="e",
                wraplength=540,
                font=("Segoe UI", 11, "bold"),
            ).pack(fill="x", pady=(6, 6))
            path = shared_paths.get(item["id"], "")
            actions = tk.Frame(card, bg=CARD)
            actions.pack(fill="x")
            button(actions, "▶ فتح الملف", lambda p=path: open_local_path(p), BLUE).pack(side="right", padx=(0, 6))
            if path and os.path.exists(path):
                button(actions, "📁 فتح المجلد", lambda p=os.path.dirname(p): open_local_path(p), "#334155").pack(side="right")

    if shared_canvas is not None and shared_canvas.winfo_exists():
        shared_canvas.update_idletasks()
        shared_canvas.configure(scrollregion=shared_canvas.bbox("all"))


def open_shared_window():
    global shared_win, shared_list_frame, shared_canvas, shared_text_box
    if shared_win is not None and shared_win.winfo_exists():
        shared_win.lift()
        refresh_shared_ui()
        return

    shared_win = tk.Toplevel(root)
    shared_win.title("الحافظة والملفات المشتركة مع الهاتف")
    shared_win.geometry("640x560")
    shared_win.configure(bg=BG)

    top_bar = tk.Frame(shared_win, bg=CARD, padx=12, pady=10)
    top_bar.pack(fill="x")
    tk.Label(
        top_bar,
        text="📋 الحافظة والملفات المشتركة (الهاتف ⇄ الكمبيوتر)",
        bg=CARD,
        fg=FG,
        font=("Segoe UI", 13, "bold"),
    ).pack(side="right")
    button(top_bar, "📁 مجلد المستلم", lambda: (os.makedirs(SHARED_DIR, exist_ok=True), open_local_path(SHARED_DIR)), "#334155").pack(side="left")

    composer = tk.Frame(shared_win, bg=BG, padx=10, pady=8)
    composer.pack(fill="x")
    tk.Label(
        composer,
        text="الصق أي نص هنا ليظهر فوراً في تطبيق الهاتف، أو أرفق صوراً وفيديوهات وملفات:",
        bg=BG,
        fg="#cbd5e1",
        anchor="e",
        font=("Segoe UI", 10),
    ).pack(fill="x", pady=(0, 4))
    shared_text_box = tk.Text(composer, height=3, bg=CARD, fg=FG, insertbackground=FG, relief="flat", font=("Segoe UI", 11))
    shared_text_box.pack(fill="x", pady=(0, 6))
    btn_row = tk.Frame(composer, bg=BG)
    btn_row.pack(fill="x")
    button(btn_row, "📤 إرسال النص للهاتف", send_clip_from_pc, BLUE).pack(side="right", padx=(6, 0))
    button(btn_row, "📋 لصق من حافظة الويندوز وإرسال", paste_pc_clipboard_and_send, "#0ea5e9").pack(side="right", padx=(6, 0))
    button(btn_row, "📎 إرفاق ملف / صورة / فيديو", attach_files_from_pc, AMBER).pack(side="left")

    container = tk.Frame(shared_win, bg=BG)
    container.pack(fill="both", expand=True, padx=6, pady=(0, 8))
    shared_canvas = tk.Canvas(container, bg=BG, highlightthickness=0)
    scrollbar = tk.Scrollbar(container, orient="vertical", command=shared_canvas.yview)
    shared_list_frame = tk.Frame(shared_canvas, bg=BG)
    shared_list_frame.bind("<Configure>", lambda e: shared_canvas.configure(scrollregion=shared_canvas.bbox("all")))
    shared_canvas.create_window((0, 0), window=shared_list_frame, anchor="nw", width=600)
    shared_canvas.configure(yscrollcommand=scrollbar.set)
    shared_canvas.pack(side="left", fill="both", expand=True)
    scrollbar.pack(side="right", fill="y")

    refresh_shared_ui()


# ============================================================
# نظام التراجع عن آخر أمر (Undo Engine)
# ============================================================

def record_undo(entry):
    undo_stack.append(entry)
    if len(undo_stack) > 50:
        undo_stack.pop(0)


def expand_path(p):
    p = str(p or "").strip().strip('"').strip("'")
    if not p:
        return ""
    return os.path.abspath(os.path.expandvars(os.path.expanduser(p)))


def is_undo_request(text):
    t = norm(text)
    patterns = (
        r"^(?:الغي|الغ|الغاء|تراجع)(?:\s+(?:عن\s+)?(?:اخر\s+امر|ما\s*قمت\s*به|الامر\s+الاخير|اخر\s+شي|كل\s+شي))?$",
        r"^(?:ارجع|رجع|اعكس)\s+(?:اخر\s+امر|كل\s+شي|الوضع\s+السابق|كما\s+كان|الملف)",
        r"^undo$",
    )
    return any(re.search(p, t) for p in patterns)


def do_move(src, dst, label=""):
    src_p = expand_path(src)
    dst_p = expand_path(dst)
    if not os.path.exists(src_p):
        return fail(f"المصدر غير موجود: {src_p}")
    if os.path.isdir(dst_p):
        target = os.path.join(dst_p, os.path.basename(src_p))
    else:
        os.makedirs(os.path.dirname(dst_p) or ".", exist_ok=True)
        target = dst_p
    final_path = shutil.move(src_p, target)
    record_undo({
        "type": "move",
        "from_now": os.path.abspath(final_path),
        "back_to": src_p,
        "desc": label or f"نقل {os.path.basename(src_p)} → {dst_p}",
    })
    ok(f"تم النقل: {src_p} ← {final_path} (قل «الغي اخر امر» لإرجاعه)")


def do_copy(src, dst):
    src_p = expand_path(src)
    dst_p = expand_path(dst)
    if not os.path.exists(src_p):
        return fail(f"المصدر غير موجود: {src_p}")
    if os.path.isdir(src_p):
        target = os.path.join(dst_p, os.path.basename(src_p)) if os.path.isdir(dst_p) else dst_p
        shutil.copytree(src_p, target)
    else:
        os.makedirs(dst_p if os.path.isdir(dst_p) else (os.path.dirname(dst_p) or "."), exist_ok=True)
        target = shutil.copy2(src_p, dst_p)
    record_undo({"type": "copy", "created": os.path.abspath(target), "desc": f"نسخ {os.path.basename(src_p)}"})
    ok(f"تم النسخ إلى: {target}")


def do_rename(src, new_name_or_path):
    src_p = expand_path(src)
    if not os.path.exists(src_p):
        return fail(f"الملف غير موجود: {src_p}")
    raw_dst = str(new_name_or_path or "").strip().strip('"')
    dst_p = expand_path(raw_dst) if (os.path.sep in raw_dst or "/" in raw_dst) else os.path.join(os.path.dirname(src_p), raw_dst)
    os.rename(src_p, dst_p)
    record_undo({"type": "rename", "from_now": dst_p, "back_to": src_p, "desc": f"إعادة تسمية {os.path.basename(src_p)}"})
    ok(f"تمت إعادة التسمية: {os.path.basename(src_p)} ← {os.path.basename(dst_p)}")


def do_mkdir(path):
    p = expand_path(path)
    if os.path.exists(p):
        return ok(f"المجلد موجود بالفعل: {p}")
    os.makedirs(p, exist_ok=True)
    record_undo({"type": "mkdir", "created": p, "desc": f"إنشاء مجلد {p}"})
    ok(f"تم إنشاء المجلد: {p}")


def do_delete_safe(path):
    p = expand_path(path)
    if not os.path.exists(p):
        return fail(f"الملف غير موجود: {p}")
    os.makedirs(UNDO_DIR, exist_ok=True)
    backup = os.path.join(UNDO_DIR, f"{int(time.time() * 1000)}_{os.path.basename(p)}")
    shutil.move(p, backup)
    record_undo({"type": "delete", "backup": backup, "original": p, "desc": f"حذف آمن لـ {os.path.basename(p)}"})
    ok(f"تم حذف {os.path.basename(p)} بشكل آمن (قل «الغي اخر امر» لاسترجاعه)")


def do_write_file(path, content):
    p = expand_path(path)
    existed = os.path.isfile(p)
    old_bytes = open(p, "rb").read() if existed else None
    os.makedirs(os.path.dirname(p) or ".", exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        f.write(str(content or ""))
    record_undo({"type": "write_file", "path": p, "existed": existed, "old_bytes": old_bytes, "desc": f"تعديل ملف {os.path.basename(p)}"})
    ok(f"تم حفظ الملف: {p}")


def undo_last():
    if not undo_stack:
        return fail("لا يوجد أمر قابل للتراجع حالياً")
    item = undo_stack.pop()
    kind = item.get("type")
    try:
        if kind in ("move", "rename"):
            src, dst = item["from_now"], item["back_to"]
            if not os.path.exists(src):
                return fail(f"تعذر التراجع: المسار غير موجود الآن ({src})")
            os.makedirs(os.path.dirname(dst) or ".", exist_ok=True)
            shutil.move(src, dst)
            return ok(f"↩ تم التراجع وإرجاع الملف إلى مكانه الأصلي: {dst}")
        if kind == "copy":
            target = item["created"]
            if os.path.isdir(target):
                shutil.rmtree(target)
            elif os.path.exists(target):
                os.remove(target)
            return ok(f"↩ تم التراجع وحذف النسخة: {target}")
        if kind == "mkdir":
            target = item["created"]
            if os.path.isdir(target):
                if os.listdir(target):
                    return fail(f"المجلد ليس فارغاً، لم أحذفه حفاظاً على ملفاتك: {target}")
                os.rmdir(target)
            return ok(f"↩ تم التراجع وحذف المجلد المنشأ: {target}")
        if kind == "delete":
            backup, original = item["backup"], item["original"]
            if not os.path.exists(backup):
                return fail("النسخة الاحتياطية غير موجودة")
            os.makedirs(os.path.dirname(original) or ".", exist_ok=True)
            shutil.move(backup, original)
            return ok(f"↩ تم استرجاع الملف المحذوف إلى: {original}")
        if kind == "write_file":
            p = item["path"]
            if item["existed"]:
                with open(p, "wb") as f:
                    f.write(item["old_bytes"])
                return ok(f"↩ تم استرجاع المحتوى السابق للملف: {p}")
            if os.path.exists(p):
                os.remove(p)
            return ok(f"↩ تم حذف الملف الجديد: {p}")
        if kind == "open_proc":
            proc = item.get("proc")
            closed = False
            if proc and proc.poll() is None:
                proc.terminate()
                closed = True
            for hwnd in item.get("new_hwnds", []):
                try:
                    ctypes.windll.user32.PostMessageW(ctypes.c_void_p(hwnd), 0x0010, 0, 0)
                    closed = True
                except Exception:
                    pass
            return ok(f"↩ تم التراجع وإغلاق: {item.get('desc', 'البرنامج')}") if closed else fail("لم أجد النافذة لإغلاقها")
        if kind == "add_command":
            if item["name"] in commands:
                del commands[item["name"]]
                save(CMDS, commands)
                refresh()
            return ok(f"↩ تم التراجع وحذف الأمر: {item['name']}")
        if kind == "remove_command":
            commands[item["name"]] = item["cmd"]
            save(CMDS, commands)
            refresh()
            return ok(f"↩ تم التراجع واسترجاع الأمر: {item['name']}")
        return fail(f"لا يمكن التراجع تلقائياً عن: {item.get('desc', kind)}")
    except Exception as e:
        return fail(f"فشل التراجع: {e}")


# ============================================================
# وظائف ويندوز والذكاء الاصطناعي السريع مع الكاش والرؤية
# ============================================================

def windows():
    if os.name != "nt":
        return []
    user32, found = ctypes.windll.user32, []

    def visit(hwnd, _):
        if user32.IsWindowVisible(hwnd):
            buf = ctypes.create_unicode_buffer(256)
            user32.GetWindowTextW(hwnd, buf, 256)
            if buf.value:
                found.append((hwnd, buf.value))
        return True

    user32.EnumWindows(ctypes.WINFUNCTYPE(ctypes.c_bool, ctypes.c_void_p, ctypes.c_void_p)(visit), 0)
    return found


def cmd_window():
    return next((h for h, t in windows() if TITLE in t), None)


def type_cmd(command):
    hwnd = cmd_window()
    if not hwnd:
        subprocess.Popen(
            f"conhost.exe cmd /k title {TITLE}",
            cwd=os.path.expanduser("~"),
            creationflags=subprocess.CREATE_NEW_CONSOLE,
        )
        for _ in range(50):
            time.sleep(0.08)
            hwnd = cmd_window()
            if hwnd:
                break
    if not hwnd:
        raise RuntimeError("تعذر العثور على نافذة CMD")
    user32 = ctypes.windll.user32
    user32.SetForegroundWindow(ctypes.c_void_p(hwnd))
    if command:
        time.sleep(0.3)
        for ch in command + "\r":
            user32.PostMessageW(ctypes.c_void_p(hwnd), 0x0102, ord(ch), 0)
            time.sleep(0.004)


def try_reversible_cmd(command):
    s = command.strip()
    m_move = re.match(r'^move\s+(?:/y\s+)?"?([^"]+)"?\s+"?([^"]+)"?$', s, re.I)
    if m_move:
        do_move(m_move.group(1), m_move.group(2))
        return True
    m_mkdir = re.match(r'^(?:mkdir|md)\s+"?([^"]+)"?$', s, re.I)
    if m_mkdir:
        do_mkdir(m_mkdir.group(1))
        return True
    m_ren = re.match(r'^(?:ren|rename)\s+"?([^"]+)"?\s+"?([^"]+)"?$', s, re.I)
    if m_ren:
        do_rename(m_ren.group(1), m_ren.group(2))
        return True
    m_copy = re.match(r'^copy\s+(?:/y\s+)?"?([^"]+)"?\s+"?([^"]+)"?$', s, re.I)
    if m_copy:
        do_copy(m_copy.group(1), m_copy.group(2))
        return True
    return False


def run_cmd(command):
    if command and try_reversible_cmd(command):
        return
    if re.search(DANGER, command, re.I) and not messagebox.askyesno("أمر خطير", command):
        return status("أُلغي", YELLOW)

    def work():
        try:
            type_cmd(command)
            root.after(0, ok, "كُتب في CMD: " + (command or "(فتح النافذة)"))
        except Exception as e:
            root.after(0, fail, str(e))

    threading.Thread(target=work, daemon=True).start()


def scripts():
    home, found = os.path.expanduser("~"), []
    for folder in ("Desktop", "Documents", "Downloads", "OneDrive"):
        root_dir = os.path.join(home, folder)
        if not os.path.isdir(root_dir):
            continue
        for path, dirs, files in os.walk(root_dir):
            dirs[:] = [
                d for d in dirs
                if not d.startswith(".")
                and d not in ("venv", "env", "node_modules", "site-packages", "__pycache__", "VoiceAssistant")
            ]
            found += [os.path.join(path, f) for f in files if f.lower().endswith(".py") and f != "assistant.py"]

    def changed(p):
        try:
            return os.path.getmtime(p)
        except OSError:
            return 0

    return sorted(found, key=changed, reverse=True)


def run_script(path):
    if not os.path.isfile(path):
        return fail("السكربت غير موجود: " + path)
    config["last_script"] = path
    save(CFG, config)
    run_cmd(f'cd /d "{os.path.dirname(path)}" && python "{os.path.basename(path)}"')


def script_request(wanted):
    if not re.search("سكربت|سكريبت", wanted):
        return False
    if "اخر" in wanted:
        last = config.get("last_script", "")
        path = last if os.path.isfile(last) else next(iter(scripts()), None)
    else:
        name = re.split("سكربت|سكريبت", wanted)[1].replace("بايثون", "").strip()
        path = next((p for p in scripts() if name and name in os.path.basename(p).lower()), None)
    if not path:
        return False
    log("السكربت: " + path)
    run_script(path)
    return True


def context():
    w, h = screen_size()
    titles = [t for _, t in windows()][:8]
    return (
        f"\nدقة الشاشة: {w}x{h} | الماوس: {'pyautogui' if HAS_PYAUTOGUI else 'ctypes'}"
        "\nالنوافذ المفتوحة: " + " | ".join(titles)
        + "\nالسكربتات: " + " | ".join(scripts()[:8])
    )


def _key_label(key, all_k):
    try:
        idx = all_k.index(key) + 1
    except ValueError:
        idx = 1
    tail = key[-4:] if len(key) >= 4 else "****"
    return f"#{idx} (..{tail})"


def _classify_key_failure(status_code, body_text=""):
    """يحدد هل الخطأ خاص بالمفتاح/الحصة ومدة الإيقاف المؤقت بالثواني قبل التحويل المباشر للمفتاح الآخر"""
    low = (body_text or "").lower()
    if status_code in (401, 403):
        return 21600, f"مرفوض ({status_code})"
    daily_hints = ("daily", "per day", "quota", "insufficient", "credit", "billing", "balance", "exhausted", "exceeded")
    if status_code == 402 or (status_code in (400, 429, 500, 503) and any(h in low for h in daily_hints)):
        return 3600, f"انتهت الحصة/الرصيد ({status_code})"
    if status_code == 429 or "rate limit" in low or "too many requests" in low:
        return 900, "تجاوز حد الطلبات (429)"
    return 0, ""


def _mark_key_cooldown(key, seconds, reason):
    if seconds <= 0:
        return
    with _key_state_lock:
        _key_cooldown[key] = (time.time() + seconds, reason)


def _order_keys_by_health(keys):
    """يرتب المفاتيح بدءاً من المفتاح النشط السليم مع تأجيل المفاتيح المتوقفة مؤقتاً"""
    now = time.time()
    start_idx = config.get("key_index", 0)
    if not isinstance(start_idx, int) or start_idx < 0 or start_idx >= len(keys):
        start_idx = 0
    rotated = keys[start_idx:] + keys[:start_idx]
    healthy, cooling = [], []
    with _key_state_lock:
        for k in rotated:
            until, _reason = _key_cooldown.get(k, (0.0, ""))
            if until > now:
                cooling.append((until, k))
            else:
                if k in _key_cooldown:
                    _key_cooldown.pop(k, None)
                healthy.append(k)
    cooling.sort(key=lambda x: x[0])
    return healthy + [k for _, k in cooling]


def get_cached_models(headers, vision=False):
    """يخزن قائمة النماذج المجانية 30 دقيقة بشكل مشترك لكل المفاتيح لتجنب استهلاك طلبات إضافية"""
    now = time.time()
    if (now - _models_cache["ts"]) < MODEL_CACHE_TTL and _models_cache["text"]:
        return list(_models_cache["vision"] if vision else _models_cache["text"])

    r = HTTP.get(API + "/models", headers=headers, timeout=12)
    if r.status_code in (401, 402, 403, 429):
        err_body = ""
        try:
            err_body = r.text[:400]
        except Exception:
            pass
        secs, reason = _classify_key_failure(r.status_code, err_body)
        raise RuntimeError(f"KEY_ERR|{secs}|{reason or r.status_code}")
    r.raise_for_status()
    skip = ("embed", "image", "tts", "whisper", "video", "rerank", "guard", "audio")
    all_free = [
        m["id"] for m in r.json()["data"]
        if m["id"].endswith(":free") and not any(s in m["id"].lower() for s in skip)
    ]
    good = ("gemini", "gpt", "qwen", "deepseek", "llama", "glm")
    text_models = sorted(all_free, key=lambda i: not any(g in i.lower() for g in good))
    vis_hints = ("vision", "-vl", "vl-", "gemini", "gpt-4o", "gpt-4.1", "pixtral")
    vision_models = [m for m in text_models if any(h in m.lower() for h in vis_hints)] or text_models

    _models_cache["text"] = text_models
    _models_cache["vision"] = vision_models
    _models_cache["ts"] = now
    return list(vision_models if vision else text_models)


def all_keys():
    cfg_single = str(config.get("api_key", "") or "").strip()
    cfg_list = config.get("api_keys", [])
    if isinstance(cfg_list, str):
        cfg_multi = [k.strip() for k in re.split(r"[,;\s]+", cfg_list) if k.strip()]
    elif isinstance(cfg_list, list):
        cfg_multi = [str(k).strip() for k in cfg_list if str(k).strip()]
    else:
        cfg_multi = []
    own = cfg_multi + ([cfg_single] if cfg_single else []) + ENV_KEYS
    return list(dict.fromkeys(k for k in own if k))


def ask_ai(text, image_b64=None):
    all_k = all_keys()
    if not all_k:
        raise RuntimeError('أضف مفاتيحك في config.json تحت "api_keys": [...] أو "api_key"، أو عبر UNOROUTER_API_KEY')

    keys = _order_keys_by_health(all_k)
    is_vision = bool(image_b64)
    model_cfg_key = "vision_model" if is_vision else "model"
    timeout_sec = 28 if is_vision else 18
    max_tokens = 580 if is_vision else 420
    error = "لا توجد نماذج مجانية"
    failed_any_key = False

    recent_turns = get_memory_snapshot(VISION_MEMORY_SEND_COUNT if is_vision else None)
    user_label = f"{text} [مرفق صورة الشاشة]" if is_vision else text
    if is_vision:
        img_mime = "image/png" if image_b64.startswith("iVBORw0KGgo") else "image/jpeg"
        messages = [
            {"role": "system", "content": VISION_PROMPT + "\n" + context()},
            *recent_turns,
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": text},
                    {"type": "image_url", "image_url": {"url": f"data:{img_mime};base64," + image_b64}},
                ],
            },
        ]
    else:
        messages = [
            {"role": "system", "content": PROMPT + "، ".join(commands) + context()},
            *recent_turns,
            {"role": "user", "content": text},
        ]

    for pos, key in enumerate(keys):
        klabel = _key_label(key, all_k)
        headers = {"Authorization": "Bearer " + key}
        try:
            models = get_cached_models(headers, vision=is_vision)
        except requests.exceptions.ConnectionError as e:
            _mark_key_cooldown(key, 60, "تعذر الاتصال")
            error = f"المفتاح {klabel}: تعذر الاتصال ({e})"
            failed_any_key = True
            continue
        except Exception as e:
            msg = str(e)
            if msg.startswith("KEY_ERR|"):
                _, secs_s, reason = msg.split("|", 2)
                _mark_key_cooldown(key, int(secs_s or 900), reason)
                error = f"المفتاح {klabel}: {reason}"
                if pos + 1 < len(keys):
                    nxt = _key_label(keys[pos + 1], all_k)
                    root.after(0, log, f"🔄 {klabel} {reason} — تحويل مباشر إلى {nxt}", "info")
            else:
                error = f"المفتاح {klabel}: {e}"
            failed_any_key = True
            continue

        preferred = config.get(model_cfg_key, "")
        if preferred in models:
            models.remove(preferred)
            models.insert(0, preferred)

        # نحاول نموذجين كحد أقصى لكل مفتاح لتجنب استنزاف الحصة اليومية
        for model in models[:2]:
            try:
                r = HTTP.post(
                    API + "/chat/completions",
                    headers=headers,
                    timeout=timeout_sec,
                    json={
                        "model": model,
                        "messages": messages,
                        "max_tokens": max_tokens,
                        "temperature": 0.2,
                    },
                )
                body_preview = ""
                if r.status_code >= 400:
                    try:
                        body_preview = r.text[:500]
                    except Exception:
                        pass
                    cool_secs, reason = _classify_key_failure(r.status_code, body_preview)
                    if cool_secs > 0:
                        _mark_key_cooldown(key, cool_secs, reason)
                        error = f"المفتاح {klabel}: {reason}"
                        failed_any_key = True
                        if pos + 1 < len(keys):
                            nxt = _key_label(keys[pos + 1], all_k)
                            root.after(0, log, f"🔄 {klabel} {reason} — تحويل فوري إلى المفتاح {nxt}", "info")
                        break
                    r.raise_for_status()

                payload = r.json()
                # بعض البوابات تعيد خطأ الحصة داخل JSON حتى مع HTTP 200
                if "error" in payload and not payload.get("choices"):
                    err_txt = json.dumps(payload.get("error"), ensure_ascii=False)
                    cool_secs, reason = _classify_key_failure(429, err_txt)
                    if cool_secs > 0:
                        _mark_key_cooldown(key, cool_secs, reason)
                        error = f"المفتاح {klabel}: {reason}"
                        failed_any_key = True
                        if pos + 1 < len(keys):
                            nxt = _key_label(keys[pos + 1], all_k)
                            root.after(0, log, f"🔄 {klabel} {reason} — تحويل فوري إلى المفتاح {nxt}", "info")
                        break
                    raise RuntimeError(err_txt[:200])

                out = payload["choices"][0]["message"]["content"]
                m_json = re.search(r"\{.*\}", out, re.S)
                if not m_json:
                    error = f"{model}: رد غير صالح"
                    continue
                data = json.loads(m_json.group())
                new_idx = all_k.index(key)
                changed = (config.get(model_cfg_key) != model) or (config.get("key_index") != new_idx)
                config[model_cfg_key] = model
                config["key_index"] = new_idx
                if changed:
                    save(CFG, config)
                if failed_any_key and pos > 0:
                    root.after(0, log, f"✅ تم إكمال الطلب بنجاح عبر المفتاح {klabel}", "ok")
                remember_turn("user", user_label)
                ai_summary = str(data.get("reply", "")).strip()
                act = str(data.get("action", "")).strip()
                val = str(data.get("value", "")).strip()
                if act and act != "chat":
                    extra = f" [نفّذت: {act}" + (f" -> {val[:100]}" if val else "") + "]"
                    ai_summary = (ai_summary + extra).strip()
                if ai_summary:
                    remember_turn("assistant", ai_summary)
                return data
            except requests.exceptions.ConnectionError as e:
                _mark_key_cooldown(key, 60, "تعذر الاتصال")
                error = f"المفتاح {klabel}: تعذر الاتصال ({e})"
                failed_any_key = True
                break
            except Exception as e:
                error = f"{klabel}/{model}: {e}"
    raise RuntimeError(error)


def look_at_screen_and_act(request_text):
    status("ألتقط الشاشة وأنظر إليها…", YELLOW)

    def work():
        try:
            b64 = capture_screen_jpeg_b64(max_width=VISION_MAX_WIDTH, quality=68)
            data = ask_ai(request_text, image_b64=b64)
            root.after(0, execute, data)
        except Exception as e:
            root.after(0, fail, f"تعذر تحليل الشاشة: {e}")

    threading.Thread(target=work, daemon=True).start()


def norm(t):
    """يوحّد جميع اللهجات العربية (اليمنية، الخليجية، المصرية، الشامية، العراقية، المغاربية، والفصحى)"""
    t = re.sub("[أإآ]", "ا", t.strip().lower()).replace("ة", "ه").replace("ى", "ي")
    # إزالة عبارات الاستئذان والتلطف بجميع اللهجات
    t = re.sub(
        r"^(?:ممكن|لو سمحت|من فضلك|بالله|لا هنت|تكفى|يا خوي|يا رجال|يا طيب|يلا|ابغى|ابي|اشتي|بدي|عايز|عاوز|اريد|اريدك|دحين|ذلحين|الحين|هالحين|دلوقتي|هسه|هلق|توا)\s+",
        "",
        t,
    )
    # توحيد أفعال الفتح والتشغيل
    t = re.sub(r"قم ب(تشغيل|فتح)|\b(?:شغل|شغلي|تفتح|افتحلي|فك|فكلي|بطل|بطللي)\b", "افتح", t)
    # توحيد أفعال الإلغاء والتراجع
    t = re.sub(r"\b(?:كنسل|الغيلي|رجعلي|تراجعلي)\b", "الغي", t)
    # توحيد كلمات الحشو الزمنية
    filler = {
        "لي", "من", "فضلك", "بسرعه", "فورا", "دحين", "ذلحين", "الحين",
        "هالحين", "دلوقتي", "هسه", "هلق", "توا", "لو", "سمحت", "بالله",
    }
    words = [w for w in t.split() if w not in filler]
    return " ".join(w[2:] if w.startswith("ال") else w for w in words)


def log(msg, tag="info"):
    history.append(msg)
    box.config(state="normal")
    box.insert("end", msg + "\n", tag)
    box.config(state="disabled")
    box.see("end")


def status(text, color):
    state.config(text="● " + text, fg=color)


def ok(msg, speak=True):
    log("✔ " + msg, "ok")
    status("تم التنفيذ", GREEN)
    if (time.time() - _last_ai_reply_ts) > 2.5:
        remember_turn("assistant", f"[نتيجة التنفيذ]: ✔ {msg}")
    if speak and (time.time() - _last_ai_reply_ts) > 2.5:
        speak_async(yemeni_done_from_msg(msg))


def fail(msg):
    log("✖ " + msg, "bad")
    status("فشل", RED)
    remember_turn("assistant", f"[نتيجة التنفيذ]: ✖ {msg}")
    speak_async("معليش، ما قدرت أنفذ الطلب. " + clean_speech_text(msg))


def shell(command, name=""):
    if command == "@phone":
        return connect_phone()
    name = name or command
    status("جار التنفيذ…", YELLOW)
    before_hwnds = {h for h, _ in windows()}

    def work():
        try:
            p = subprocess.Popen(command, shell=True, cwd=os.path.expanduser("~"))
            try:
                code = p.wait(timeout=3)
            except subprocess.TimeoutExpired:
                code = 0
            after_hwnds = [h for h, _ in windows() if h not in before_hwnds]
            if code == 0:
                record_undo({"type": "open_proc", "proc": p, "new_hwnds": after_hwnds, "desc": name})
                root.after(0, ok, "أُرسل للتشغيل: " + name)
            else:
                root.after(0, fail, f"{name} (رمز الخطأ {code})")
        except Exception as e:
            root.after(0, fail, str(e))

    threading.Thread(target=work, daemon=True).start()


def connect_phone():
    if listening:
        return ok("الاستماع يعمل بالفعل")
    roots = (os.environ.get("ProgramFiles(x86)", ""), os.environ.get("ProgramFiles", ""))
    paths = [os.path.join(r, "WOMic", "WOMicClient.exe") for r in roots if r]
    exe = next((p for p in paths if os.path.isfile(p)), None)
    if not exe:
        return fail("لم أجد WOMicClient.exe، ثبّت WO Mic Client على الكمبيوتر")
    try:
        if not any("WO Mic" in title for _, title in windows()):
            os.startfile(exe)
    except OSError as e:
        return fail(str(e))
    status("اضغط ▶ في الهاتف، ثم Connect في الكمبيوتر إن لم يتصل تلقائياً", YELLOW)
    log("أنتظر 20 ثانية حتى يتم الاتصال…")

    def finish():
        try:
            name = mic_type()
        except Exception as e:
            return fail(f"لا يوجد مايك صالح: {e}")
        if "wo mic" not in name.lower():
            os.startfile("ms-settings:sound")
            return fail("اختر WO Mic في Input من إعدادات الصوت ثم أعد الأمر. الحالي: " + name)
        ok("مايك الهاتف جاهز")
        listen()

    root.after(20000, finish)


def execute(data):
    action = data.get("action")
    value = str(data.get("value", "")).strip()
    dest = str(data.get("dest", "")).strip()
    content = data.get("content", "")
    reply = str(data.get("reply", "")).strip()
    if reply and action != "gui_steps":
        log("المساعد: " + reply)
        speak_async(reply, is_ai_reply=True)
    try:
        if action == "undo":
            undo_last()
        elif action == "copy_line":
            gui_copy_line(value or "المفكرة", int(data.get("line", 1)))
        elif action == "copy_all":
            gui_copy_all(value or "المفكرة")
        elif action == "focus_window":
            hwnd, title = find_window(value)
            if hwnd and focus_window_hwnd(hwnd):
                ok(f"تم إظهار النافذة: {title}")
            else:
                fail(f"لم أجد نافذة مفتوحة باسم: {value}")
        elif action == "gui_steps":
            run_gui_steps(data.get("steps", []), data.get("reply", ""))
        elif action == "look_screen":
            look_at_screen_and_act(value or "اوصف ما يوجد على الشاشة")
        elif action == "move":
            do_move(value, dest)
        elif action == "copy":
            do_copy(value, dest)
        elif action == "rename":
            do_rename(value, dest)
        elif action == "mkdir":
            do_mkdir(value)
        elif action == "delete":
            do_delete_safe(value)
        elif action == "write_file":
            do_write_file(value, content)
        elif action == "custom" and value in commands:
            shell(commands[value], value)
        elif action in ("search", "url"):
            if action == "search":
                value = "https://www.google.com/search?q=" + urllib.parse.quote(value)
            elif not value.startswith(("http://", "https://")):
                value = "https://" + value
            webbrowser.open(value)
            ok("فُتح المتصفح")
        elif action == "cmd":
            run_cmd(value)
        elif action == "script":
            run_script(value)
        elif action == "open":
            if value.lower() == "cmd":
                run_cmd("")
            else:
                before = {h for h, _ in windows()}
                os.startfile(value)
                time.sleep(0.6)
                after = [h for h, _ in windows() if h not in before]
                record_undo({"type": "open_proc", "proc": None, "new_hwnds": after, "desc": value})
                ok("فُتح: " + value)
        else:
            status("تم الرد", GREEN)
    except Exception as e:
        fail(str(e))


def handle(text, spoken=False):
    text = text.strip()
    if not text:
        return
    # منع إرسال نفس الأمر مرتين متتاليتين خلال 2.5 ثانية (حماية من استنزاف حصة API)
    now_cmd = time.time()
    if text == _last_handled_cmd["text"] and (now_cmd - _last_handled_cmd["ts"]) < 2.5:
        return
    _last_handled_cmd["text"] = text
    _last_handled_cmd["ts"] = now_cmd
    if not spoken:
        log("أنت: " + text, "you")
    else:
        last_spoken_var.set("🎤 آخر ما قلته: " + text)

    # 0. أوامر التحكم بالصوت نفسه (شغّل/أطفئ المجيب الصوتي أو اختر ذكر/أنثى)
    t_norm = norm(text)
    if re.search(r"(?:اطفي|وقف|اغلق|اسكت|اكتم)\s+(?:الصوت|المجيب|المتكلم)", t_norm):
        if config.get("tts_enabled", True):
            toggle_tts()
        return
    if re.search(r"(?:افتح|شغل|فعل)\s+(?:الصوت|المجيب|المتكلم)", t_norm):
        if not config.get("tts_enabled", True):
            toggle_tts()
        else:
            speak_async("المجيب الصوتي شغّال بالفعل، أبشر.")
        return
    if re.search(r"(?:صوت|خلي الصوت|غير الصوت)\s+(?:انثى|بنت|حرمه|مريم)", t_norm):
        if config.get("tts_gender") != "female":
            toggle_tts_gender()
        return
    if re.search(r"(?:صوت|خلي الصوت|غير الصوت)\s+(?:ذكر|رجل|رجال|صالح)", t_norm):
        if config.get("tts_gender") != "male":
            toggle_tts_gender()
        return

    if re.search(r"(?:محادثه جديده|امسح الذاكره|انسي المحادثه|انسى المحادثه|ابدا من جديد)", t_norm):
        clear_chat_memory()
        return

    # 1. التراجع الفوري
    if is_undo_request(text):
        remember_turn("user", text)
        speak_async(yemeni_start("undo"))
        return undo_last()

    # 2. مسار محلي فوري للماوس المرئي والنوافذ والتظليل والنسخ والنظر للشاشة (0ms!)
    local_gui = parse_local_gui_command(text)
    if local_gui:
        kind = local_gui[0]
        if kind == "copy_line":
            speak_async(yemeni_start("copy_line", local_gui[1]))
            return gui_copy_line(local_gui[1], local_gui[2])
        if kind == "copy_all":
            speak_async(yemeni_start("copy_all", local_gui[1]))
            return gui_copy_all(local_gui[1])
        if kind == "focus":
            focus_window_hwnd(local_gui[1])
            return ok(f"تم إظهار النافذة: {local_gui[2]}")
        if kind == "look":
            speak_async(yemeni_start("look"))
            return look_at_screen_and_act(local_gui[1])

    wanted = norm(text)
    if wanted in ("افتح cmd", "افتح موجه اوامر"):
        speak_async(yemeni_start("open", "موجه الأوامر"))
        return run_cmd("")
    if script_request(wanted):
        speak_async(yemeni_start("open", "السكربت"))
        return
    typed = re.match(r"\s*(?:اكتب|نفذ)\s+(.+)", text)
    if typed:
        speak_async("تمام، دحين بأنفذ الأمر في موجه الأوامر.")
        return run_cmd(typed[1])

    # 3. تنفيذ فوري للأوامر المحفوظة (مثل: افتح المتصفح) مع رد صوتي يمني قبل وبعد
    for name, command in commands.items():
        if norm(name) == wanted:
            remember_turn("user", text)
            speak_async(yemeni_start("open", name.replace("افتح ", "")))
            return shell(command, name)

    found = re.match(r"\s*ابحث\s+(?:لي\s+)?(?:عن\s+)?(.+)", text)
    if found:
        speak_async(yemeni_start("search", found[1]))
        return execute({"action": "search", "value": found[1], "reply": "تمام، دحين بأبحث لك عن " + found[1]})

    status("أفكر بسرعة…", YELLOW)

    def work():
        try:
            data = ask_ai(text)
            root.after(0, execute, data)
        except Exception as e:
            root.after(0, fail, f"تعذر الاتصال بالذكاء الاصطناعي: {e}")

    threading.Thread(target=work, daemon=True).start()


def send(event=None):
    handle(entry.get())
    entry.delete(0, "end")


def refresh():
    side.delete(0, "end")
    for name in commands:
        side.insert("end", name)


def selected():
    pick = side.curselection()
    return side.get(pick[0]) if pick else None


def run_selected(event=None):
    if selected():
        handle(selected())


def add_command():
    name = simpledialog.askstring("أمر جديد", "العبارة التي ستقولها:", parent=root)
    if not name:
        return
    target = simpledialog.askstring("أمر جديد", "مسار البرنامج أو الملف، أو رابط، أو أمر CMD:", parent=root)
    if target:
        target = target.strip().strip('"')
        if os.path.exists(target) or target.startswith("http"):
            target = f'start "" "{target}"'
        name = name.strip()
        commands[name] = target
        save(CMDS, commands)
        refresh()
        record_undo({"type": "add_command", "name": name, "desc": f"إضافة الأمر {name}"})
        ok("أُضيف الأمر: " + name)


def remove_command():
    name = selected()
    if name in DEFAULTS:
        fail("الأوامر الافتراضية لا تُحذف")
    elif name:
        old_cmd = commands[name]
        del commands[name]
        save(CMDS, commands)
        refresh()
        record_undo({"type": "remove_command", "name": name, "cmd": old_cmd, "desc": f"حذف الأمر {name}"})
        ok("حُذف: " + name)


def test_ai():
    handle("قل لي مرحبا")


# ============================================================
# الاستماع الصوتي المستمر والتنفيذ الفوري
# ============================================================

def record(stream, limit=None):
    """يسجل كلامك وينتظر حتى تنهي جملتك طبيعياً (~1.9 ثانية صمت) ويتجاهل الضوضاء القصيرة لحماية حصة API"""
    frames, silent, spoke, peak, noise, count, loud_streak = [], 0, False, 0, [], 0, 0
    while listening or limit:
        if not limit and tts_speaking:
            break
        chunk = bytes(stream.read(1600)[0])
        samples = memoryview(chunk).cast("h")
        level = sum(map(abs, samples)) // len(samples)
        peak, count = max(peak, level), count + 1
        if len(noise) < 6:
            noise.append(level)
        threshold = max(140, min(noise) * 2.8)
        loud = level > threshold
        if not limit and count % 5 == 0:
            root.after(0, meter, level, int(threshold))
        loud_streak = loud_streak + 1 if loud else 0
        if not spoke and loud_streak >= 2:
            spoke = True
        silent = 0 if loud else silent + 1
        frames.append(chunk)
        if not spoke:
            frames = frames[-6:]
        if limit and count >= limit:
            break
        # كل إطار = 0.1 ثانية، لذلك 18 إطار صمت ≈ 1.9 ثانية انتظار طبيعي بعد نهاية الكلام
        if not limit and spoke and (silent > 18 or len(frames) > 300):
            break
    return b"".join(frames), peak


def open_mic():
    import sounddevice as sd
    return sd.RawInputStream(samplerate=16000, channels=1, dtype="int16", blocksize=1600)


def meter(level, threshold):
    if listening:
        bars = "▮" * min(15, level // max(1, threshold // 3))
        status(f"أستمع دائماً | المستوى {level} {bars}", GREEN)


def heard(text):
    last_spoken_var.set("🎤 آخر ما قلته: " + text)
    entry.delete(0, "end")
    entry.insert(0, text)
    log("🎤 قلت: " + text, "you")
    handle(text, spoken=True)


def listen_loop():
    global listening
    import speech_recognition as sr
    recognizer = sr.Recognizer()
    while listening:
        try:
            # تجاهل المايك مؤقتاً أثناء حديث المجيب الصوتي حتى لا يسمع نفسه
            if tts_speaking:
                time.sleep(0.15)
                continue
            with open_mic() as stream:
                data, _ = record(stream)
            if not listening or tts_speaking:
                continue
            root.after(0, status, "جار فهم الأمر الصوتي…", YELLOW)
            audio = sr.AudioData(data, 16000, 2)
            primary_lang = config.get("stt_dialect", "ar-YE")
            text = None
            try:
                text = recognizer.recognize_google(audio, language=primary_lang)
            except sr.UnknownValueError:
                # محاولة ثانية تلقائية بلهجة عربية بديلة لفهم أوسع
                fallback_lang = "ar-SA" if primary_lang != "ar-SA" else "ar-EG"
                try:
                    text = recognizer.recognize_google(audio, language=fallback_lang)
                except sr.UnknownValueError:
                    continue
            if text and len(text.strip()) >= 2:
                root.after(0, heard, text.strip())
        except sr.RequestError as e:
            root.after(0, log, f"⚠ مشكلة مؤقتة بالإنترنت، أواصل الاستماع: {e}", "bad")
            time.sleep(1)
        except Exception as e:
            root.after(0, log, f"⚠ تعثر المايك مؤقتاً، أعيد المحاولة: {e}", "bad")
            time.sleep(1.2)
    root.after(0, lambda: mic.config(text="🎤 تشغيل الاستماع", bg=BLUE))


def listen():
    global listening, listener
    listening = not listening
    if not listening:
        mic.config(text="🎤 تشغيل الاستماع", bg=BLUE)
        return status("الاستماع متوقف", YELLOW)
    mic.config(text="⏹ إيقاف الاستماع", bg=RED)
    status("الاستماع مستمر دائماً… تكلم مباشرة", GREEN)
    if not (listener and listener.is_alive()):
        listener = threading.Thread(target=listen_loop, daemon=True)
        listener.start()


def mic_type():
    import sounddevice as sd
    sd._terminate()
    sd._initialize()
    name = sd.query_devices(kind="input")["name"]
    for api in sd.query_hostapis():
        if "WASAPI" in api["name"] and api["default_input_device"] >= 0:
            name = sd.query_devices(api["default_input_device"])["name"]
    low = name.lower()
    if any(w in low for w in ("bluetooth", "hands-free", "handsfree", "bthhf", "ag audio")):
        kind = "سماعة بلوتوث"
    elif "usb" in low:
        kind = "مايك أو سماعة USB سلكية"
    elif any(w in low for w in ("headset", "headphone", "external", "jack")):
        kind = "سماعة سلكية غالباً"
    elif any(w in low for w in ("array", "internal", "built")):
        kind = "المايك المدمج في الجهاز"
    else:
        kind = "مدخل مايك"
    return f"{kind} — {name}"


def test_mic():
    if listening:
        return fail("أوقف الاستماع أولاً ثم افحص المايك")
    status("فحص المايك: تكلم الآن 3 ثوان", YELLOW)

    def work():
        try:
            root.after(0, log, "نوع المايك: " + mic_type())
            with open_mic() as stream:
                _, peak = record(stream, limit=30)
            if peak > 100:
                root.after(0, ok, f"المايك يعمل، مستوى الصوت {peak}")
            else:
                root.after(0, fail, f"الصوت ضعيف أو المايك مكتوم (المستوى {peak})")
        except Exception as e:
            root.after(0, fail, f"لا يوجد مايك صالح: {e}")

    threading.Thread(target=work, daemon=True).start()


# ============================================================
# استقبال أوامر الهاتف + الحافظة المشتركة + تبادل الملفات الخام
# ============================================================

def read_line_sock(conn, limit=65536):
    data = bytearray()
    while len(data) < limit:
        ch = conn.recv(1)
        if not ch:
            break
        if ch == b"\n":
            break
        data.extend(ch)
    return bytes(data)


def recv_exact_to_file(conn, size, dest_path):
    remaining = int(size)
    with open(dest_path, "wb") as f:
        while remaining > 0:
            chunk = conn.recv(min(CHUNK_SIZE, remaining))
            if not chunk:
                raise IOError("انقطع الاتصال قبل اكتمال استلام الملف")
            f.write(chunk)
            remaining -= len(chunk)


def send_json(conn, obj):
    conn.sendall((json.dumps(obj, ensure_ascii=False) + "\n").encode("utf-8"))


def serve(sock):
    while True:
        conn, _ = sock.accept()
        threading.Thread(target=client, args=(conn,), daemon=True).start()


def client(conn):
    with conn:
        try:
            conn.settimeout(60)
            raw_line = read_line_sock(conn, limit=1024 * 1024)
            if not raw_line:
                return
            msg = json.loads(raw_line.decode("utf-8"))

            if failed["count"] >= 5:
                conn.sendall("تم القفل بسبب رموز خاطئة، أعد تشغيل المساعد".encode("utf-8"))
                return
            if str(msg.get("pin")) != config["pin"]:
                failed["count"] += 1
                if msg.get("type"):
                    send_json(conn, {"ok": False, "error": "الرمز السري خاطئ"})
                else:
                    conn.sendall("الرمز السري خاطئ".encode("utf-8"))
                return

            req_type = msg.get("type")

            if req_type == "clip_set":
                text = str(msg.get("text", "")).strip()
                if not text:
                    return send_json(conn, {"ok": False, "error": "النص فارغ"})
                entry = add_shared_item("clip", "phone", text=text)
                root.after(0, log, f"📋 وصل نص من الهاتف للحافظة ({len(text)} حرف)", "ok")
                return send_json(conn, {"ok": True, "id": entry["id"]})

            if req_type == "clip_get":
                since_id = int(msg.get("since", 0))
                with shared_lock:
                    items = [dict(i) for i in shared_items if i["id"] > since_id]
                return send_json(conn, {"ok": True, "items": items})

            if req_type == "file_upload":
                name = str(msg.get("name", "file.bin"))
                size = int(msg.get("size", 0))
                mime = str(msg.get("mime", ""))
                if size < 0 or size > MAX_UPLOAD_BYTES:
                    return send_json(conn, {"ok": False, "error": "حجم الملف غير مدعوم"})
                dest_path, saved_name = unique_dest(SHARED_DIR, name)
                conn.settimeout(300)
                recv_exact_to_file(conn, size, dest_path)
                entry = add_shared_item("file", "phone", name=saved_name, size=size, mime=mime, path=dest_path)
                root.after(0, log, f"📎 استُلم ملف من الهاتف: {saved_name} ({format_size(size)})", "ok")
                return send_json(conn, {"ok": True, "id": entry["id"], "name": saved_name})

            if req_type == "file_download":
                item_id = int(msg.get("id", 0))
                with shared_lock:
                    path = shared_paths.get(item_id, "")
                    meta = next((i for i in shared_items if i["id"] == item_id), None)
                if not path or not meta or not os.path.isfile(path):
                    return send_json(conn, {"ok": False, "error": "الملف غير موجود"})
                size = os.path.getsize(path)
                conn.settimeout(300)
                send_json(conn, {
                    "ok": True,
                    "name": meta["name"],
                    "size": size,
                    "mime": meta.get("mime", "application/octet-stream"),
                })
                with open(path, "rb") as f:
                    while True:
                        chunk = f.read(CHUNK_SIZE)
                        if not chunk:
                            break
                        conn.sendall(chunk)
                return

            if req_type == "input_event":
                ok_ev = handle_remote_input(msg)
                return send_json(conn, {"ok": bool(ok_ev)})

            if msg.get("text") == "__ping__":
                conn.sendall(b"OK")
                return

            spoken_text = str(msg.get("text", "")).strip()
            start = len(history)
            root.after(0, lambda t=spoken_text: (
                last_spoken_var.set("🎤 من الهاتف: " + t),
                log("📱 قلت: " + t, "you"),
                handle(t, spoken=True),
            ))
            for _ in range(60):
                time.sleep(0.25)
                if any(l.startswith(("✔", "✖", "المساعد:")) for l in history[start:]):
                    break
            new_lines = history[start:]
            ai_lines = [l.split(":", 1)[1].strip() for l in new_lines if l.startswith("المساعد:")]
            if ai_lines:
                answer = "\n".join(ai_lines)
            else:
                res_lines = [l for l in new_lines if l.startswith(("✔", "✖"))]
                answer = "\n".join(res_lines) if res_lines else ("\n".join(new_lines) or "وصل الأمر")
            conn.sendall(answer.encode("utf-8"))
        except (OSError, ValueError, AttributeError, json.JSONDecodeError) as e:
            try:
                conn.sendall(f"✖ خطأ: {e}".encode("utf-8"))
            except OSError:
                pass


def _type_unicode_sendinput(text):
    """يكتب النص العربي أو الإنجليزي مباشرة عبر Win32 SendInput بدون المساس بالحافظة"""
    if os.name != "nt" or not text:
        return
    u32 = ctypes.windll.user32
    ULONG_PTR = ctypes.c_uint64 if ctypes.sizeof(ctypes.c_void_p) == 8 else ctypes.c_uint32

    class KEYBDINPUT(ctypes.Structure):
        _fields_ = [
            ("wVk", ctypes.c_uint16),
            ("wScan", ctypes.c_uint16),
            ("dwFlags", ctypes.c_uint32),
            ("time", ctypes.c_uint32),
            ("dwExtraInfo", ULONG_PTR),
        ]

    class _INPUTUNION(ctypes.Union):
        _fields_ = [("ki", KEYBDINPUT), ("pad", ctypes.c_ubyte * 32)]

    class INPUT(ctypes.Structure):
        _fields_ = [("type", ctypes.c_uint32), ("u", _INPUTUNION)]

    INPUT_KEYBOARD = 1
    KEYEVENTF_UNICODE = 0x0004
    KEYEVENTF_KEYUP = 0x0002

    # تحويل النص إلى وحدات UTF-16 لدعم العربية والرموز التعبيرية
    utf16 = str(text).encode("utf-16-le")
    units = [int.from_bytes(utf16[i:i + 2], "little") for i in range(0, len(utf16), 2)]
    events = []
    for code_unit in units:
        if code_unit == 0x000D:
            continue
        if code_unit == 0x000A:
            # Enter
            for flags in (0, KEYEVENTF_KEYUP):
                inp = INPUT()
                inp.type = INPUT_KEYBOARD
                inp.u.ki = KEYBDINPUT(0x0D, 0, flags, 0, 0)
                events.append(inp)
            continue
        for flags in (KEYEVENTF_UNICODE, KEYEVENTF_UNICODE | KEYEVENTF_KEYUP):
            inp = INPUT()
            inp.type = INPUT_KEYBOARD
            inp.u.ki = KEYBDINPUT(0, code_unit, flags, 0, 0)
            events.append(inp)
    if events:
        arr = (INPUT * len(events))(*events)
        u32.SendInput(len(events), arr, ctypes.sizeof(INPUT))


_REMOTE_VK = {
    "enter": 0x0D,
    "return": 0x0D,
    "backspace": 0x08,
    "tab": 0x09,
    "esc": 0x1B,
    "escape": 0x1B,
    "space": 0x20,
    "left": 0x25,
    "up": 0x26,
    "right": 0x27,
    "down": 0x28,
    "delete": 0x2E,
}


def handle_remote_input(msg):
    """يعالج أوامر الماوس العائم والعجلة والكلك والكيبورد القادمة من الهاتف بزمن استجابة شبه صفري"""
    if os.name != "nt":
        return False
    ev = str(msg.get("ev", "")).lower()
    u = ctypes.windll.user32
    try:
        if ev == "move":
            dx = max(-250, min(250, int(round(float(msg.get("dx", 0))))))
            dy = max(-250, min(250, int(round(float(msg.get("dy", 0))))))
            if dx or dy:
                u.mouse_event(0x0001, dx, dy, 0, 0)  # MOUSEEVENTF_MOVE
            return True
        if ev == "click":
            btn = str(msg.get("btn", "left")).lower()
            if btn == "right":
                u.mouse_event(0x0008, 0, 0, 0, 0)
                time.sleep(0.015)
                u.mouse_event(0x0010, 0, 0, 0, 0)
            elif btn == "double":
                for _ in range(2):
                    u.mouse_event(0x0002, 0, 0, 0, 0)
                    time.sleep(0.015)
                    u.mouse_event(0x0004, 0, 0, 0, 0)
                    time.sleep(0.04)
            elif btn == "middle":
                u.mouse_event(0x0020, 0, 0, 0, 0)
                time.sleep(0.015)
                u.mouse_event(0x0040, 0, 0, 0, 0)
            else:
                u.mouse_event(0x0002, 0, 0, 0, 0)
                time.sleep(0.015)
                u.mouse_event(0x0004, 0, 0, 0, 0)
            return True
        if ev == "scroll":
            dy = max(-600, min(600, int(round(float(msg.get("dy", 0))))))
            if dy:
                u.mouse_event(0x0800, 0, 0, dy, 0)  # MOUSEEVENTF_WHEEL
            return True
        if ev == "text":
            txt = str(msg.get("text", ""))
            if txt:
                _type_unicode_sendinput(txt)
            return True
        if ev == "key":
            k = str(msg.get("key", "")).lower()
            vk = _REMOTE_VK.get(k)
            if vk:
                u.keybd_event(vk, 0, 0, 0)
                time.sleep(0.015)
                u.keybd_event(vk, 0, 0x0002, 0)
                return True
    except Exception:
        return False
    return False


def remote_input_udp_server():
    """خادم UDP سريع على المنفذ 5052 لتحريك الماوس والعجلة والكيبورد من الهاتف بلا تأخير"""
    udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        udp.bind(("0.0.0.0", 5052))
        while True:
            raw, _ = udp.recvfrom(4096)
            if failed["count"] >= 5:
                continue
            try:
                msg = json.loads(raw.decode("utf-8"))
                if str(msg.get("pin")) != config.get("pin"):
                    failed["count"] += 1
                    continue
                handle_remote_input(msg)
            except (ValueError, UnicodeDecodeError, TypeError):
                continue
    except OSError:
        pass


def discovery():
    udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        udp.bind(("0.0.0.0", 5051))
        while True:
            data, sender = udp.recvfrom(64)
            if data == b"AI-ASSISTANT?":
                udp.sendto(b"AI-ASSISTANT!", sender)
    except OSError:
        pass


def start_servers():
    os.makedirs(SHARED_DIR, exist_ok=True)
    threading.Thread(target=discovery, daemon=True).start()
    threading.Thread(target=remote_input_udp_server, daemon=True).start()
    if "pin" not in config:
        config["pin"] = f"{secrets.randbelow(10**6):06d}"
        save(CFG, config)
    for kind in ("Wi-Fi", "بلوتوث"):
        try:
            if kind == "Wi-Fi":
                sock = socket.socket()
                sock.bind(("0.0.0.0", 5050))
            else:
                sock = socket.socket(socket.AF_BLUETOOTH, socket.SOCK_STREAM, socket.BTPROTO_RFCOMM)
                sock.bind(("00:00:00:00:00:00", 4))
            sock.listen()
            threading.Thread(target=serve, args=(sock,), daemon=True).start()
            log(f"✔ استقبال الهاتف والملفات عبر {kind} يعمل", "ok")
        except (OSError, AttributeError) as e:
            log(f"✖ {kind}: {e}", "bad")
    ips = socket.gethostbyname_ex(socket.gethostname())[2]
    log(f"IP الكمبيوتر: {' أو '.join(ips)} | الرمز السري: {config['pin']}")
    screen_mode = "مفعلة (Pillow)" if HAS_PIL else ("مفعلة (Win32 GDI بدون PowerShell)" if os.name == "nt" else "تحتاج pillow")
    tts_mode = "edge-tts (يمني عصبي)" if HAS_EDGE_TTS else "غير مثبتة — اضغط زر «📥 تثبيت الصوت»"
    log(f"التحكم المرئي بالماوس: {'pyautogui' if HAS_PYAUTOGUI else 'ctypes (البديل المدمج)'} | رؤية الشاشة: {screen_mode}")
    log(f"المجيب الصوتي: {tts_mode}")
    log("✔ الماوس العائم والعجلة والكيبورد من الهاتف: UDP 5052 يعمل", "ok")


# ============================================================
# بناء الواجهة الرئيسية
# ============================================================

def button(parent, text, fn, color=CARD):
    return tk.Button(
        parent,
        text=text,
        command=fn,
        bg=color,
        fg="white",
        relief="flat",
        activebackground=BLUE,
        activeforeground="white",
        cursor="hand2",
        font=("Segoe UI", 10, "bold"),
        padx=12,
        pady=6,
    )


root = tk.Tk()
root.title("المساعد الذكي")
root.geometry("940x650")
root.configure(bg=BG)

top = tk.Frame(root, bg=CARD, padx=14, pady=10)
top.pack(fill="x")
tk.Label(top, text="✦ المساعد الذكي", bg=CARD, fg=FG, font=("Segoe UI", 16, "bold")).pack(side="right")
shared_btn = button(top, "📋 الحافظة والملفات (0)", open_shared_window, "#0284c7")
shared_btn.pack(side="left", padx=(0, 6))
button(top, "👁 انظر للشاشة", lambda: look_at_screen_and_act("اوصف ما يوجد على الشاشة"), "#4f46e5").pack(side="left", padx=(0, 10))
state = tk.Label(top, text="● جاهز", bg=CARD, fg=GREEN, font=("Segoe UI", 11))
state.pack(side="left")

# شريط المجيب الصوتي اليمني واختيار الذكر/الأنثى واللهجة
voice_bar = tk.Frame(root, bg="#131e33", padx=12, pady=6)
voice_bar.pack(fill="x")
tts_btn = button(voice_bar, "🔊 الصوت: مفعّل", toggle_tts, "#059669")
tts_btn.pack(side="right", padx=(6, 0))
gender_btn = button(voice_bar, "👨 ذكر (صالح)", toggle_tts_gender, "#2563eb")
gender_btn.pack(side="right", padx=(6, 0))
button(voice_bar, "🔊 اختبار", test_tts, "#0f766e").pack(side="right", padx=(6, 0))
button(voice_bar, "🧹 محادثة جديدة", clear_chat_memory, "#475569").pack(side="right", padx=(6, 0))
install_tts_btn = button(voice_bar, "📥 تثبيت الصوت", install_edge_tts_now, "#d97706")
if not HAS_EDGE_TTS:
    install_tts_btn.pack(side="right", padx=(6, 0))
tk.Label(voice_bar, text="لهجة الاستماع:", bg="#131e33", fg="#cbd5e1", font=("Segoe UI", 10)).pack(side="left", padx=(6, 4))
current_label = next((k for k, v in DIALECTS.items() if v == config.get("stt_dialect", "ar-YE")), "يمني (ar-YE)")
dialect_var = tk.StringVar(value=current_label)
dialect_menu = tk.OptionMenu(voice_bar, dialect_var, *DIALECTS.keys(), command=set_stt_dialect)
dialect_menu.config(bg=CARD, fg=FG, relief="flat", highlightthickness=0, font=("Segoe UI", 9, "bold"))
dialect_menu["menu"].config(bg=CARD, fg=FG)
dialect_menu.pack(side="left")
refresh_voice_controls()

last_spoken_var = tk.StringVar(value="🎤 آخر ما قلته: —")
spoken_bar = tk.Label(
    root,
    textvariable=last_spoken_var,
    bg="#162135",
    fg="#93c5fd",
    anchor="e",
    padx=14,
    pady=6,
    font=("Segoe UI", 11, "bold"),
)
spoken_bar.pack(fill="x")

bottom = tk.Frame(root, bg=BG, padx=12, pady=10)
bottom.pack(side="bottom", fill="x")
mic = button(bottom, "🎤 تشغيل الاستماع", listen, BLUE)
mic.pack(side="left")
button(bottom, "إرسال", send, BLUE).pack(side="left", padx=8)
entry = tk.Entry(
    bottom,
    bg=CARD,
    fg=FG,
    insertbackground=FG,
    relief="flat",
    justify="right",
    font=("Segoe UI", 13),
)
entry.pack(side="left", fill="x", expand=True, ipady=8)
entry.bind("<Return>", send)

panel = tk.Frame(root, bg=BG, padx=10, pady=10)
panel.pack(side="right", fill="y")
for label, fn, col in (
    ("▶ تشغيل", run_selected, CARD),
    ("↩ تراجع عن آخر أمر", undo_last, AMBER),
    ("👁 انظر للشاشة", lambda: look_at_screen_and_act("اوصف ما يوجد على الشاشة"), "#4f46e5"),
    ("📋 الحافظة والملفات", open_shared_window, "#0284c7"),
    ("＋ إضافة أمر", add_command, CARD),
    ("🗑 حذف", remove_command, CARD),
    ("⚡ اختبار الذكاء", test_ai, CARD),
    ("🎙 فحص المايك", test_mic, CARD),
):
    button(panel, label, fn, col).pack(side="bottom", fill="x", pady=2)

side = tk.Listbox(
    panel,
    bg=CARD,
    fg=FG,
    relief="flat",
    highlightthickness=0,
    width=24,
    justify="right",
    selectbackground=BLUE,
    font=("Segoe UI", 11),
)
side.pack(fill="both", expand=True, pady=(0, 6))
side.bind("<Double-Button-1>", run_selected)

box = scrolledtext.ScrolledText(
    root,
    wrap="word",
    bg=BG,
    fg=FG,
    relief="flat",
    font=("Segoe UI", 12),
    padx=12,
    pady=12,
    state="disabled",
)
box.pack(fill="both", expand=True)
for tag, color in (("you", "#93c5fd"), ("info", FG), ("ok", GREEN), ("bad", RED)):
    box.tag_config(tag, foreground=color, justify="right", spacing3=8)

refresh()
start_servers()
log("جرّب الآن: «انسخ أول سطر من المفكرة المفتوحة» وسيتحرك الماوس أمامك ويظلله وينسخه فوراً دون CMD!")
root.mainloop()
