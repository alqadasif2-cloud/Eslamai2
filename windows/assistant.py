import ctypes
import datetime
import json
import mimetypes
import os
import re
import secrets
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.parse
import webbrowser
import tkinter as tk
from tkinter import filedialog, messagebox, simpledialog, scrolledtext
import requests

BASE = os.path.dirname(sys.executable if getattr(sys, "frozen", False) else os.path.abspath(__file__))
CFG = os.path.join(BASE, "config.json")
CMDS = os.path.join(BASE, "commands.json")
UNDO_DIR = os.path.join(os.path.expanduser("~"), ".ai_assistant_undo")
SHARED_DIR = os.path.join(os.path.expanduser("~"), "AssistantShared", "Received")
MAX_UPLOAD_BYTES = 500 * 1024 * 1024  # 500 MB safety limit
CHUNK_SIZE = 65536
API = "https://api.unorouter.com/v1"

# ضع مفتاحك في متغير البيئة UNOROUTER_API_KEY أو داخل config.json تحت المفتاح "api_key"
ENV_KEYS = [k for k in [os.environ.get("UNOROUTER_API_KEY", "").strip()] if k]

PROMPT = """أنت مساعد يتحكم بويندوز 10. رد بكائن JSON فقط دون أي نص آخر:
{"action":"open|url|search|cmd|script|custom|move|copy|rename|mkdir|delete|write_file|undo|chat","value":"...","dest":"...","content":"...","reply":"رد قصير بالعربية"}
- open: اسم برنامج أو مسار.
- url: رابط.
- search: نص البحث.
- move: نقل ملف أو مجلد (value: المسار الأصلي، dest: المسار الهدف أو المجلد).
- copy: نسخ ملف أو مجلد (value: المسار الأصلي، dest: المسار الهدف).
- rename: إعادة تسمية (value: المسار الأصلي، dest: الاسم أو المسار الجديد).
- mkdir: إنشاء مجلد (value: مسار المجلد).
- delete: حذف آمن قابل للاسترجاع (value: مسار الملف أو المجلد).
- write_file: إنشاء أو تعديل ملف نصي (value: المسار، content: المحتوى الجديد).
- undo: إلغاء آخر أمر وإرجاع كل شيء كما كان.
- cmd: أمر CMD (فارغ لفتح النافذة فقط).
- script: المسار الكامل لسكربت بايثون من القائمة.
- custom: اسم أمر محفوظ من القائمة.
- chat: إجابة عادية داخل reply.
الأوامر المحفوظة: """


def load(path, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def save(path, data):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)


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

# ============================================================
# الحافظة المشتركة وتبادل الملفات والصور والفيديوهات
# ============================================================

shared_lock = threading.Lock()
shared_items = []
shared_seq = 0
shared_paths = {}  # id -> absolute file path on disk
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
            "kind": kind,  # "clip" or "file"
            "from": source,  # "phone" or "pc"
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
    try:
        clip = root.clipboard_get()
    except tk.TclError:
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
    ok(f"تمت إتاحة {len(paths)} ملف للهاتف (يظهر الآن للتنزيل في التطبيق)")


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
    shared_text_box = tk.Text(
        composer,
        height=3,
        bg=CARD,
        fg=FG,
        insertbackground=FG,
        relief="flat",
        font=("Segoe UI", 11),
    )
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
    shared_list_frame.bind(
        "<Configure>",
        lambda e: shared_canvas.configure(scrollregion=shared_canvas.bbox("all")),
    )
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
    record_undo({
        "type": "copy",
        "created": os.path.abspath(target),
        "desc": f"نسخ {os.path.basename(src_p)} → {target}",
    })
    ok(f"تم النسخ إلى: {target} (قل «الغي اخر امر» لحذف النسخة)")


def do_rename(src, new_name_or_path):
    src_p = expand_path(src)
    if not os.path.exists(src_p):
        return fail(f"الملف غير موجود: {src_p}")
    raw_dst = str(new_name_or_path or "").strip().strip('"')
    if os.path.sep in raw_dst or "/" in raw_dst:
        dst_p = expand_path(raw_dst)
    else:
        dst_p = os.path.join(os.path.dirname(src_p), raw_dst)
    os.rename(src_p, dst_p)
    record_undo({
        "type": "rename",
        "from_now": dst_p,
        "back_to": src_p,
        "desc": f"إعادة تسمية {os.path.basename(src_p)} → {os.path.basename(dst_p)}",
    })
    ok(f"تمت إعادة التسمية: {os.path.basename(src_p)} ← {os.path.basename(dst_p)}")


def do_mkdir(path):
    p = expand_path(path)
    if os.path.exists(p):
        return ok(f"المجلد موجود بالفعل: {p}")
    os.makedirs(p, exist_ok=True)
    record_undo({
        "type": "mkdir",
        "created": p,
        "desc": f"إنشاء مجلد {p}",
    })
    ok(f"تم إنشاء المجلد: {p} (قل «الغي اخر امر» لحذفه)")


def do_delete_safe(path):
    p = expand_path(path)
    if not os.path.exists(p):
        return fail(f"الملف غير موجود: {p}")
    os.makedirs(UNDO_DIR, exist_ok=True)
    backup = os.path.join(UNDO_DIR, f"{int(time.time() * 1000)}_{os.path.basename(p)}")
    shutil.move(p, backup)
    record_undo({
        "type": "delete",
        "backup": backup,
        "original": p,
        "desc": f"حذف آمن لـ {os.path.basename(p)}",
    })
    ok(f"تم حذف {os.path.basename(p)} بشكل آمن (قل «الغي اخر امر» لاسترجاعه)")


def do_write_file(path, content):
    p = expand_path(path)
    existed = os.path.isfile(p)
    old_bytes = None
    if existed:
        with open(p, "rb") as f:
            old_bytes = f.read()
    os.makedirs(os.path.dirname(p) or ".", exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        f.write(str(content or ""))
    record_undo({
        "type": "write_file",
        "path": p,
        "existed": existed,
        "old_bytes": old_bytes,
        "desc": f"تعديل/إنشاء ملف {os.path.basename(p)}",
    })
    ok(f"تم حفظ الملف: {p} (يمكن التراجع عن هذا التعديل)")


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
                    return fail(f"المجلد ليس فارغاً، لم أَحذفه حفاظاً على ملفاتك: {target}")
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
            if closed:
                return ok(f"↩ تم التراجع وإغلاق: {item.get('desc', 'البرنامج')}")
            return fail("لم أجد النافذة لإغلاقها تلقائياً")

        if kind == "add_command":
            name = item["name"]
            if name in commands:
                del commands[name]
                save(CMDS, commands)
                refresh()
            return ok(f"↩ تم التراجع وحذف الأمر المضاف: {name}")

        if kind == "remove_command":
            commands[item["name"]] = item["cmd"]
            save(CMDS, commands)
            refresh()
            return ok(f"↩ تم التراجع واسترجاع الأمر: {item['name']}")

        return fail(f"لا يمكن التراجع تلقائياً عن: {item.get('desc', kind)}")
    except Exception as e:
        return fail(f"فشل التراجع: {e}")


# ============================================================
# وظائف ويندوز والذكاء الاصطناعي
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
            time.sleep(0.1)
            hwnd = cmd_window()
            if hwnd:
                break
    if not hwnd:
        raise RuntimeError("تعذر العثور على نافذة CMD")
    user32 = ctypes.windll.user32
    user32.SetForegroundWindow(ctypes.c_void_p(hwnd))
    if command:
        time.sleep(0.4)
        for ch in command + "\r":
            user32.PostMessageW(ctypes.c_void_p(hwnd), 0x0102, ord(ch), 0)
            time.sleep(0.005)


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
            found += [
                os.path.join(path, f) for f in files
                if f.lower().endswith(".py") and f != "assistant.py"
            ]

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
    titles = [t for _, t in windows()][:15]
    return (
        "\nأنت تنفذ الأوامر فعلياً عبر هذا البرنامج."
        "\nللنقل/النسخ/إعادة التسمية/الإنشاء/الحذف استخدم actions الخاصة بها حتى يدعم البرنامج التراجع."
        "\nالنوافذ المفتوحة: " + " | ".join(titles)
        + "\nالسكربتات (الأحدث أولاً): " + " | ".join(scripts()[:30])
    )


def free_models(headers):
    r = requests.get(API + "/models", headers=headers, timeout=30)
    r.raise_for_status()
    skip = ("embed", "image", "tts", "whisper", "video", "rerank", "guard", "audio")
    ids = [
        m["id"] for m in r.json()["data"]
        if m["id"].endswith(":free") and not any(s in m["id"].lower() for s in skip)
    ]
    good = ("deepseek", "qwen", "gpt", "gemini", "glm", "llama")
    return sorted(ids, key=lambda i: not any(g in i.lower() for g in good))


def all_keys():
    own = [config.get("api_key", "").strip()] + ENV_KEYS
    return list(dict.fromkeys(k for k in own if k))


def ask_ai(text):
    keys = all_keys()
    if not keys:
        raise RuntimeError("أضف api_key في config.json أو متغير البيئة UNOROUTER_API_KEY")
    if config.get("key_index", 0) < len(keys):
        keys.insert(0, keys.pop(config.get("key_index", 0)))
    error = "لا توجد نماذج مجانية"
    for number, key in enumerate(keys, 1):
        headers = {"Authorization": "Bearer " + key}
        try:
            models = free_models(headers)
        except Exception as e:
            error = f"المفتاح {number}: {e}"
            continue
        if config["model"] in models:
            models.remove(config["model"])
            models.insert(0, config["model"])
        for model in models[:6]:
            try:
                r = requests.post(
                    API + "/chat/completions",
                    headers=headers,
                    timeout=30,
                    json={
                        "model": model,
                        "messages": [
                            {"role": "system", "content": PROMPT + "، ".join(commands) + context()},
                            {"role": "user", "content": text},
                        ],
                    },
                )
                if r.status_code in (401, 402, 403):
                    error = f"المفتاح {number} مرفوض ({r.status_code})"
                    break
                r.raise_for_status()
                out = r.json()["choices"][0]["message"]["content"]
                data = json.loads(re.search(r"\{.*\}", out, re.S).group())
                config["model"] = model
                config["key_index"] = all_keys().index(key)
                save(CFG, config)
                return data
            except Exception as e:
                error = f"{model}: {e}"
    raise RuntimeError(error)


def norm(t):
    t = re.sub("[أإآ]", "ا", t.strip().lower()).replace("ة", "ه").replace("ى", "ي")
    t = re.sub(r"^(?:ممكن|لو سمحت|من فضلك|يلا|ابغى|اريد|اريدك)\s+", "", t)
    t = re.sub(r"قم ب(تشغيل|فتح)|\b(?:شغل|تفتح|افتحلي)\b", "افتح", t)
    words = [w for w in t.split() if w not in ("لي", "من", "فضلك", "بسرعه", "فورا")]
    return " ".join(w[2:] if w.startswith("ال") else w for w in words)


def log(msg, tag="info"):
    history.append(msg)
    box.config(state="normal")
    box.insert("end", msg + "\n", tag)
    box.config(state="disabled")
    box.see("end")


def status(text, color):
    state.config(text="● " + text, fg=color)


def ok(msg):
    log("✔ " + msg, "ok")
    status("تم التنفيذ", GREEN)


def fail(msg):
    log("✖ " + msg, "bad")
    status("فشل", RED)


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
                code = p.wait(timeout=4)
            except subprocess.TimeoutExpired:
                code = 0
            after_hwnds = [h for h, _ in windows() if h not in before_hwnds]
            if code == 0:
                record_undo({
                    "type": "open_proc",
                    "proc": p,
                    "new_hwnds": after_hwnds,
                    "desc": name,
                })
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
    if data.get("reply"):
        log("المساعد: " + str(data.get("reply")))
    try:
        if action == "undo":
            undo_last()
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
                time.sleep(0.8)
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
    if not spoken:
        log("أنت: " + text, "you")
    else:
        last_spoken_var.set("🎤 آخر ما قلته: " + text)

    if is_undo_request(text):
        return undo_last()

    wanted = norm(text)
    if wanted in ("افتح cmd", "افتح موجه اوامر"):
        return run_cmd("")
    if script_request(wanted):
        return
    typed = re.match(r"\s*(?:اكتب|نفذ)\s+(.+)", text)
    if typed:
        return run_cmd(typed[1])

    for name, command in commands.items():
        if norm(name) == wanted:
            return shell(command, name)

    found = re.match(r"\s*ابحث\s+(?:لي\s+)?(?:عن\s+)?(.+)", text)
    if found:
        return execute({"action": "search", "value": found[1], "reply": "أبحث عن " + found[1]})

    status("أسأل الذكاء الاصطناعي…", YELLOW)

    def work():
        try:
            root.after(0, execute, ask_ai(text))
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
    frames, silent, spoke, peak, noise, count = [], 0, False, 0, [], 0
    while listening or limit:
        chunk = bytes(stream.read(1600)[0])
        samples = memoryview(chunk).cast("h")
        level = sum(map(abs, samples)) // len(samples)
        peak, count = max(peak, level), count + 1
        if len(noise) < 5:
            noise.append(level)
        threshold = max(60, min(noise) * 2.3)
        loud = level > threshold
        if not limit and count % 5 == 0:
            root.after(0, meter, level, int(threshold))
        spoke = spoke or loud
        silent = 0 if loud else silent + 1
        frames.append(chunk)
        if not spoke:
            frames = frames[-5:]
        if limit and count >= limit:
            break
        if not limit and spoke and (silent > 7 or len(frames) > 150):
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
            with open_mic() as stream:
                data, _ = record(stream)
            if not listening:
                break
            root.after(0, status, "جار فهم الأمر الصوتي…", YELLOW)
            try:
                text = recognizer.recognize_google(sr.AudioData(data, 16000, 2), language="ar-SA")
                if text and text.strip():
                    root.after(0, heard, text.strip())
            except sr.UnknownValueError:
                continue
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
    """يقرأ سطر JSON بايت-بايت حتى \\n دون ابتلاع بايتات الملف الثنائي التي تليه"""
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

            # --- الحافظة المشتركة: الهاتف -> الكمبيوتر ---
            if req_type == "clip_set":
                text = str(msg.get("text", "")).strip()
                if not text:
                    return send_json(conn, {"ok": False, "error": "النص فارغ"})
                entry = add_shared_item("clip", "phone", text=text)
                root.after(0, log, f"📋 وصل نص من الهاتف للحافظة ({len(text)} حرف)", "ok")
                return send_json(conn, {"ok": True, "id": entry["id"]})

            # --- الحافظة والملفات المشتركة: الهاتف يقرأ القائمة ---
            if req_type == "clip_get":
                since_id = int(msg.get("since", 0))
                with shared_lock:
                    items = [dict(i) for i in shared_items if i["id"] > since_id]
                return send_json(conn, {"ok": True, "items": items})

            # --- رفع ملف / صورة / فيديو: الهاتف -> الكمبيوتر ---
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

            # --- تنزيل ملف / صورة / فيديو: الكمبيوتر -> الهاتف ---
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

            # --- الأوامر الصوتية والنصية ---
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
                time.sleep(0.4)
                if any(l.startswith(("✔", "✖", "المساعد")) for l in history[start:]):
                    break
            answer = "\n".join(history[start:]) or "وصل الأمر"
            conn.sendall(answer.encode("utf-8"))
        except (OSError, ValueError, AttributeError, json.JSONDecodeError) as e:
            try:
                conn.sendall(f"✖ خطأ: {e}".encode("utf-8"))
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
    log(f"مجلد الملفات المستلمة: {SHARED_DIR}")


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
root.geometry("880x620")
root.configure(bg=BG)

top = tk.Frame(root, bg=CARD, padx=14, pady=10)
top.pack(fill="x")
tk.Label(top, text="✦ المساعد الذكي", bg=CARD, fg=FG, font=("Segoe UI", 16, "bold")).pack(side="right")
shared_btn = button(top, "📋 الحافظة والملفات (0)", open_shared_window, "#0284c7")
shared_btn.pack(side="left", padx=(0, 12))
state = tk.Label(top, text="● جاهز", bg=CARD, fg=GREEN, font=("Segoe UI", 11))
state.pack(side="left")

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
log("جرّب: افتح المتصفح، أو: الغي اخر امر، أو افتح زر «📋 الحافظة والملفات» لتبادل النصوص والصور والفيديوهات مع الهاتف.")
root.mainloop()
