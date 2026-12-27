import React, { useMemo, useState } from "react";
import {
  CheckCircle2,
  Copy,
  Check,
  Smartphone,
  FileCode2,
  FolderTree,
  GitBranch,
  Mic,
  MicOff,
  RotateCcw,
  ClipboardPaste,
  Paperclip,
  Download,
  MousePointer2,
  Keyboard,
  ChevronDown,
  ChevronUp,
  Send,
} from "lucide-react";
import { ANDROID_FILES } from "../data/androidFiles";

interface SharedPreviewItem {
  id: number;
  kind: "clip" | "file";
  from: "phone" | "pc";
  text?: string;
  name?: string;
  size?: string;
  icon?: string;
  time: string;
}

const FIXES = [
  "تصميم حديث وسلس بتقسيم بطاقات أنيقة: شريط علوي ثابت + تبويبان منمّقان + تمرير ناعم + قسم إعدادات اتصال قابل للطي حتى لا يزدحم التطبيق.",
  "مربع كتابة أوامر يتوسع تلقائياً للأعلى (1–5 أسطر) مثبّت في الأسفل داخل حاوية مستقلة بحيث لا يحجب أبداً أزرار «تشغيل المايك» و«إلغاء آخر أمر».",
  "ماوس عائم عصري بحجم مناسب للإصبع (FloatingControlService): اسحب اللوحة لتحريك مؤشر الكمبيوتر بسلاسة عبر UDP 5052، مع عجلة تمرير في الوسط (▲≡▼)، وزرّي كليك يسار ويمين، ومقبض تصغير إلى أيقونة حافة، وتبديل لإبقائه ظاهراً أو إخفائه عند الخروج من التطبيق.",
  "كيبورد مخفي بجانب الماوس العائم يظهر بضغطة زر «⌨ كيبورد» لكتابة العربية والإنجليزية مباشرة على الكمبيوتر عبر Win32 SendInput Unicode دون لمس الحافظة، مع أزرار سريعة (↵ / ⌫ / مسافة / Tab / Esc).",
  "دقة كتابة عربية مثل كيبورد جوجل + انتظار طبيعي حتى تنتهي من الكلام (~2.2 ثانية صمت على الهاتف و~1.9 ثانية على الكمبيوتر) + ذاكرة محادثة دائمة (chat_history.json).",
  "حماية حصة API وتحويل تلقائي فوري بين المفاتيح: عند توقف أي مفتاح (429 / 401 / 402 / 403 / انتهاء الحصة أو الرصيد) ينتقل فوراً للمفتاح التالي مع فترة تهدئة تلقائية، وتم تقليل استهلاك التوكنات (ذاكرة 8 رسائل للنص و4 للصورة + max_tokens + محاولتان لكل مفتاح + كاش مشترك للنماذج + منع الضوضاء وتكرار الأوامر).",
  "التقاط شاشة نقي عبر Win32 GDI بدون حظر Windows Defender + زر «📥 تثبيت الصوت» للصوت اليمني + الحافظة المشتركة والملفات بالاتجاهين + مسار GitHub Actions الجاهز لبناء APK.",
];

export function AndroidAppTab() {
  const [selectedPath, setSelectedPath] = useState<string>("windows/assistant.py");
  const [copiedPath, setCopiedPath] = useState<string | null>(null);

  // Phone preview state matching upgraded MainActivity.java
  const [phoneTab, setPhoneTab] = useState<"voice" | "shared">("voice");
  const [previewTtsOn, setPreviewTtsOn] = useState(true);
  const [previewGender, setPreviewGender] = useState<"male" | "female">("male");
  const [previewDialectIdx, setPreviewDialectIdx] = useState(0);
  const dialectLabels = ["يمني", "خليجي/سعودي", "مصري", "شامي", "عربي عام"];
  const [previewIp, setPreviewIp] = useState("192.168.1.10");
  const [previewPin, setPreviewPin] = useState("123456");
  const [previewBt, setPreviewBt] = useState(false);
  const [previewMicOn, setPreviewMicOn] = useState(false);
  const [previewSpoken, setPreviewSpoken] = useState("لا يوجد أمر صوتي بعد");
  const [previewCmd, setPreviewCmd] = useState("");
  const [previewConnOpen, setPreviewConnOpen] = useState(false);
  const [previewOverlayOn, setPreviewOverlayOn] = useState(true);
  const [previewKeepOutside, setPreviewKeepOutside] = useState(true);
  const [previewKbOpen, setPreviewKbOpen] = useState(false);
  const [previewDockCollapsed, setPreviewDockCollapsed] = useState(false);
  const [previewFloatText, setPreviewFloatText] = useState("");
  const [previewLogs, setPreviewLogs] = useState<string[]>([
    "جاهز — فعّل المايك الدائم أو استخدم الماوس العائم.",
  ]);

  const [clipInput, setClipInput] = useState("");
  const [sharedStatus, setSharedStatus] = useState("معاينة لتبادل الحافظة والملفات (الهاتف ⇄ الكمبيوتر)");
  const [sharedPreview, setSharedPreview] = useState<SharedPreviewItem[]>([
    {
      id: 2,
      kind: "file",
      from: "pc",
      icon: "🖼",
      name: "screenshot.png",
      size: "420 KB",
      time: "17:06",
    },
    {
      id: 1,
      kind: "clip",
      from: "pc",
      text: "مثال لنص ملصوق من الكمبيوتر يظهر تلقائياً في الهاتف مع زر نسخ.",
      time: "17:05",
    },
  ]);

  const activeFile = useMemo(
    () => ANDROID_FILES.find((f) => f.path === selectedPath) ?? ANDROID_FILES[0],
    [selectedPath]
  );

  const lines = useMemo(() => activeFile.content.split("\n"), [activeFile]);

  const handleCopy = async (path: string, content: string) => {
    try {
      await navigator.clipboard.writeText(content);
      setCopiedPath(path);
      setTimeout(() => setCopiedPath(null), 1800);
    } catch {
      // Clipboard may be blocked in restricted iframe
    }
  };

  const handleDownload = (pathOrName: string, content: string, mime = "text/plain;charset=utf-8") => {
    const fileName = pathOrName.split("/").pop() || pathOrName;
    const blob = new Blob([content], { type: mime });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = fileName;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  const handleDownloadConfigTemplate = () => {
    const template = JSON.stringify(
      {
        api_keys: ["PUT_FIRST_API_KEY_HERE", "PUT_SECOND_API_KEY_HERE"],
        tts_enabled: true,
        tts_gender: "male",
        stt_dialect: "ar-YE",
      },
      null,
      2
    );
    handleDownload("config.json", template, "application/json;charset=utf-8");
  };

  const pushLog = (msg: string) => {
    setPreviewLogs((prev) => [...prev.slice(-8), msg]);
  };

  const simulateVoice = (phrase: string) => {
    setPreviewSpoken(phrase);
    setPreviewCmd(phrase);
    if (phrase === "الغي اخر امر") {
      pushLog("🎤 قلت: الغي اخر امر\n↩ تم التراجع وإرجاع الملف إلى مكانه الأصلي (معاينة).");
    } else {
      pushLog(`🎤 قلت: ${phrase}\n✔ أُرسل فوراً إلى الكمبيوتر دون انتظار Enter (معاينة).`);
    }
  };

  const sendPreviewClip = () => {
    const txt = clipInput.trim();
    if (!txt) {
      setSharedStatus("اكتب أو الصق نصاً أولاً");
      return;
    }
    setSharedPreview((prev) => [
      { id: Date.now(), kind: "clip", from: "phone", text: txt, time: "الآن" },
      ...prev,
    ]);
    setClipInput("");
    setSharedStatus("✔ أُرسل النص — يظهر الآن في سكربت المساعد مع زر نسخ (معاينة)");
  };

  const addPreviewAttachment = (name: string, icon: string, size: string) => {
    setSharedPreview((prev) => [
      { id: Date.now(), kind: "file", from: "phone", name, icon, size, time: "الآن" },
      ...prev,
    ]);
    setSharedStatus(`✔ أُرسل ${name} إلى ~/AssistantShared/Received/ (معاينة)`);
  };

  return (
    <div className="space-y-6">
      {/* Top Status Card */}
      <div className="rounded-lg border border-emerald-500/30 bg-emerald-500/10 p-4">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="space-y-1">
            <div className="flex items-center gap-2 text-emerald-300">
              <CheckCircle2 className="h-5 w-5 shrink-0" />
              <h2 className="text-base font-bold text-white">
                تطوير تصميم «مساعدي» + مربع أوامر يتوسع تلقائياً + ماوس وكيبورد عائم أنيق
              </h2>
            </div>
            <p className="text-xs leading-relaxed text-emerald-100/90">
              تم تحديث واجهة الأندرويد بتصميم سلس من البطاقات، مع مربع كتابة لا يحجب الأزرار السفلية أبداً،
              وإضافة خدمة الماوس العائم (<code dir="ltr" className="font-mono text-emerald-200">FloatingControlService</code>) بعجلة في الوسط وكيبورد مخفي يكتب العربية والإنجليزية مباشرة على الكمبيوتر عبر{" "}
              <code dir="ltr" className="font-mono text-emerald-200">windows/assistant.py</code> (منفذ UDP 5052).
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => {
                const py = ANDROID_FILES.find((f) => f.path === "windows/assistant.py");
                if (py) handleDownload(py.path, py.content, "text/x-python;charset=utf-8");
              }}
              className="inline-flex cursor-pointer items-center gap-1.5 rounded-md bg-emerald-600 px-3 py-2 text-xs font-semibold text-white transition-colors hover:bg-emerald-500"
            >
              <Download className="h-3.5 w-3.5" />
              تنزيل assistant.py
            </button>
            <button
              type="button"
              onClick={() => {
                const req = ANDROID_FILES.find((f) => f.path === "windows/requirements.txt");
                if (req) handleDownload(req.path, req.content, "text/plain;charset=utf-8");
              }}
              className="inline-flex cursor-pointer items-center gap-1.5 rounded-md bg-slate-700 px-3 py-2 text-xs font-semibold text-white transition-colors hover:bg-slate-600"
            >
              <Download className="h-3.5 w-3.5" />
              تنزيل requirements.txt
            </button>
            <button
              type="button"
              onClick={handleDownloadConfigTemplate}
              className="inline-flex cursor-pointer items-center gap-1.5 rounded-md bg-amber-600 px-3 py-2 text-xs font-semibold text-white transition-colors hover:bg-amber-500"
            >
              <Download className="h-3.5 w-3.5" />
              تنزيل قالب config.json
            </button>
            <button
              type="button"
              onClick={() => {
                const wf = ANDROID_FILES.find((f) => f.path === ".github/workflows/build.yml");
                if (wf) handleCopy(wf.path, wf.content);
              }}
              className="inline-flex cursor-pointer items-center gap-1.5 rounded-md bg-slate-800 px-3 py-2 text-xs font-semibold text-slate-200 ring-1 ring-slate-700 transition-colors hover:bg-slate-700"
            >
              {copiedPath === ".github/workflows/build.yml" ? (
                <>
                  <Check className="h-3.5 w-3.5 text-emerald-400" />
                  تم نسخ build.yml
                </>
              ) : (
                <>
                  <Copy className="h-3.5 w-3.5" />
                  نسخ build.yml
                </>
              )}
            </button>
            <button
              type="button"
              onClick={() => {
                const py = ANDROID_FILES.find((f) => f.path === "windows/assistant.py");
                if (py) handleCopy(py.path, py.content);
              }}
              className="inline-flex cursor-pointer items-center gap-1.5 rounded-md bg-blue-600 px-3 py-2 text-xs font-semibold text-white transition-colors hover:bg-blue-500"
            >
              {copiedPath === "windows/assistant.py" ? (
                <>
                  <Check className="h-3.5 w-3.5" />
                  تم نسخ assistant.py
                </>
              ) : (
                <>
                  <Copy className="h-3.5 w-3.5" />
                  نسخ assistant.py المطوّر
                </>
              )}
            </button>
          </div>
        </div>
      </div>

      {/* Preview + Features Grid */}
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-[324px_1fr]">
        {/* Phone Preview with BOTH tabs + Floating Mouse Dock Preview */}
        <div className="flex flex-col items-center gap-3">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-slate-300">
            <Smartphone className="h-4 w-4 text-blue-400" />
            معاينة تطبيق «مساعدي» المطوّر
          </div>
          <div className="flex w-full max-w-[308px] flex-col overflow-hidden rounded-[28px] border-[6px] border-slate-700 bg-[#0b1220] shadow-2xl shadow-black/50">
            <div dir="ltr" className="flex items-center justify-between bg-[#060a14] px-4 py-1.5 text-[10px] text-slate-400">
              <span>9:41</span>
              <span className={`h-2 w-12 rounded-full ${previewMicOn ? "bg-emerald-500/80" : "bg-slate-800"}`} />
              <span>{previewMicOn ? "MIC ON" : "Wi-Fi"}</span>
            </div>

            {/* Sticky Header + Segmented Tabs */}
            <div dir="rtl" className="border-b border-[#1e2d47] bg-[#0b1220] px-3 pt-2.5 pb-2 text-xs text-[#e2e8f0]">
              <div className="mb-2 flex items-center justify-between">
                <span className="text-sm font-bold text-white">✦ مساعدي</span>
                <span className={`text-[10px] font-medium ${previewMicOn ? "text-emerald-400" : "text-slate-400"}`}>
                  {previewMicOn ? "● أستمع في الخلفية" : "● جاهز"}
                </span>
              </div>
              <div className="grid grid-cols-2 gap-1 rounded-xl bg-[#131e33] p-1">
                <button
                  type="button"
                  onClick={() => setPhoneTab("voice")}
                  className={`cursor-pointer rounded-lg px-2 py-1.5 text-[10.5px] font-bold transition-colors ${
                    phoneTab === "voice" ? "bg-[#3b82f6] text-white" : "text-slate-300 hover:bg-white/5"
                  }`}
                >
                  🎤 الأوامر والمايك
                </button>
                <button
                  type="button"
                  onClick={() => setPhoneTab("shared")}
                  className={`cursor-pointer rounded-lg px-2 py-1.5 text-[10.5px] font-bold transition-colors ${
                    phoneTab === "shared" ? "bg-[#3b82f6] text-white" : "text-slate-300 hover:bg-white/5"
                  }`}
                >
                  📋 الحافظة ({sharedPreview.length})
                </button>
              </div>
            </div>

            {phoneTab === "voice" ? (
              <div dir="rtl" className="flex flex-col text-xs text-[#e2e8f0]">
                {/* Smooth Scrollable Cards Body */}
                <div className="max-h-[305px] space-y-2 overflow-y-auto p-2.5">
                  {/* Card 1: Voice & Dialect */}
                  <div className="space-y-1.5 rounded-2xl border border-[#22304a] bg-[#131e33] p-2">
                    <div className="text-[10px] font-semibold text-slate-400">الصوت واللهجة</div>
                    <div className="grid grid-cols-2 gap-1.5">
                      <button
                        type="button"
                        onClick={() => {
                          const next = !previewTtsOn;
                          setPreviewTtsOn(next);
                          pushLog(next ? "🔊 تمام، شغّلت لك المجيب الصوتي." : "🔇 تم إيقاف المجيب الصوتي.");
                        }}
                        className={`cursor-pointer rounded-lg px-2 py-1.5 text-[10px] font-bold text-white ${
                          previewTtsOn ? "bg-[#059669]" : "bg-[#475569]"
                        }`}
                      >
                        {previewTtsOn ? "🔊 الصوت: مفعّل" : "🔇 الصوت: متوقف"}
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          const next = previewGender === "male" ? "female" : "male";
                          setPreviewGender(next);
                          pushLog(
                            next === "female"
                              ? "👩 أهلاً بك، أنا مريم. دحين بأرد عليك بصوت يمني."
                              : "👨 حياك الله، أنا صالح. دحين بأرد عليك بصوت يمني."
                          );
                        }}
                        className={`cursor-pointer rounded-lg px-2 py-1.5 text-[10px] font-bold text-white ${
                          previewGender === "female" ? "bg-[#9333ea]" : "bg-[#2563eb]"
                        }`}
                      >
                        {previewGender === "female" ? "👩 أنثى (مريم)" : "👨 ذكر (صالح)"}
                      </button>
                    </div>
                    <div className="grid grid-cols-2 gap-1.5">
                      <button
                        type="button"
                        onClick={() => simulateVoice("افتح المتصفح وابحث عن أخبار اليمن")}
                        className="cursor-pointer rounded-lg bg-[#0f766e] px-2 py-1.5 text-[10px] font-bold text-white"
                      >
                        🎙 إملاء جوجل
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          const next = (previewDialectIdx + 1) % dialectLabels.length;
                          setPreviewDialectIdx(next);
                          pushLog(`🗣 تم ضبط لهجة الكتابة الصوتية: ${dialectLabels[next]}`);
                        }}
                        className="cursor-pointer rounded-lg bg-[#334155] px-2 py-1.5 text-[10px] font-bold text-white"
                      >
                        🗣 {dialectLabels[previewDialectIdx]}
                      </button>
                    </div>
                  </div>

                  {/* Card 2: Floating Mouse Overlay Controls */}
                  <div className="space-y-1.5 rounded-2xl border border-[#22304a] bg-[#131e33] p-2">
                    <div className="flex items-center justify-between text-[10px] font-semibold text-slate-400">
                      <span>الماوس والكيبورد العائم</span>
                      <span className={previewOverlayOn ? "text-emerald-400" : "text-slate-500"}>
                        {previewOverlayOn ? "ظاهر" : "مخفي"}
                      </span>
                    </div>
                    <button
                      type="button"
                      onClick={() => {
                        const next = !previewOverlayOn;
                        setPreviewOverlayOn(next);
                        pushLog(next ? "🖱 تم إظهار الماوس العائم (معاينة)." : "🖱 تم إخفاء الماوس العائم (معاينة).");
                      }}
                      className={`inline-flex w-full cursor-pointer items-center justify-center gap-1.5 rounded-lg px-2 py-1.5 text-[10.5px] font-bold text-white ${
                        previewOverlayOn ? "bg-[#0284c7]" : "bg-[#1e293b] ring-1 ring-[#334155]"
                      }`}
                    >
                      <MousePointer2 className="h-3.5 w-3.5" />
                      {previewOverlayOn ? "إخفاء الماوس العائم" : "إظهار الماوس العائم"}
                    </button>
                    <label className="flex cursor-pointer items-center gap-2 text-[10px] text-slate-300">
                      <input
                        type="checkbox"
                        checked={previewKeepOutside}
                        onChange={(e) => {
                          setPreviewKeepOutside(e.target.checked);
                          pushLog(
                            e.target.checked
                              ? "✔ سيبقى الماوس ظاهراً عند إغلاق التطبيق."
                              : "✔ سيختفي الماوس تلقائياً عند الخروج من التطبيق."
                          );
                        }}
                        className="accent-blue-500"
                      />
                      يبقى ظاهراً عند الخروج/إغلاق التطبيق
                    </label>
                  </div>

                  {/* Card 3: Collapsible Connection Settings */}
                  <div className="rounded-2xl border border-[#22304a] bg-[#131e33]">
                    <button
                      type="button"
                      onClick={() => setPreviewConnOpen((v) => !v)}
                      className="flex w-full cursor-pointer items-center justify-between px-2.5 py-2 text-[10.5px] font-semibold text-slate-200"
                    >
                      <span>⚙ إعدادات الاتصال ({previewIp})</span>
                      {previewConnOpen ? <ChevronUp className="h-3.5 w-3.5" /> : <ChevronDown className="h-3.5 w-3.5" />}
                    </button>
                    {previewConnOpen && (
                      <div className="space-y-1.5 border-t border-[#22304a] px-2.5 py-2">
                        <input
                          type="text"
                          value={previewIp}
                          onChange={(e) => setPreviewIp(e.target.value)}
                          placeholder="IP الكمبيوتر (للواي فاي)"
                          className="w-full rounded-lg border border-[#334155] bg-[#0b1220] px-2 py-1 text-right text-[10.5px] text-white outline-none focus:border-blue-400"
                        />
                        <input
                          type="text"
                          value={previewPin}
                          onChange={(e) => setPreviewPin(e.target.value)}
                          placeholder="الرمز السري"
                          className="w-full rounded-lg border border-[#334155] bg-[#0b1220] px-2 py-1 text-right text-[10.5px] text-white outline-none focus:border-blue-400"
                        />
                        <label className="flex cursor-pointer items-center gap-2 text-[10px] text-slate-300">
                          <input
                            type="checkbox"
                            checked={previewBt}
                            onChange={(e) => setPreviewBt(e.target.checked)}
                            className="accent-blue-500"
                          />
                          استخدام البلوتوث
                        </label>
                      </div>
                    )}
                  </div>

                  {/* Live Speech Banner */}
                  <div className="rounded-xl border border-[#1d4ed8]/40 bg-[#172554]/50 px-2.5 py-1.5 text-[10px] font-medium text-[#93c5fd]">
                    🎤 آخر ما قلته: {previewSpoken}
                  </div>

                  {/* Log Card */}
                  <div className="max-h-[82px] min-h-[56px] space-y-1 overflow-y-auto rounded-2xl border border-[#22304a] bg-[#0f172a] p-2 text-[10px] leading-relaxed text-slate-200 whitespace-pre-wrap">
                    {previewLogs.map((l, idx) => (
                      <p key={idx}>{l}</p>
                    ))}
                  </div>
                </div>

                {/* Pinned Bottom Composer Dock (auto-expands upward, never covers buttons) */}
                <div className="space-y-1.5 border-t border-[#22304a] bg-[#131e33] px-2.5 pt-2 pb-2.5">
                  <div className="flex items-end gap-1.5">
                    <textarea
                      rows={Math.min(4, Math.max(1, previewCmd.split("\n").length + (previewCmd.length > 34 ? 1 : 0)))}
                      value={previewCmd}
                      onChange={(e) => setPreviewCmd(e.target.value)}
                      placeholder="اكتب أمرك (يتوسع للأعلى تلقائياً)…"
                      className="max-h-20 min-h-[34px] flex-1 resize-none overflow-y-auto rounded-xl border border-[#334155] bg-[#0b1220] px-2.5 py-1.5 text-right text-[10.5px] leading-snug text-white placeholder-slate-500 outline-none focus:border-blue-400"
                    />
                    <button
                      type="button"
                      onClick={() => {
                        const txt = previewCmd.trim();
                        if (!txt) return;
                        pushLog(`أنت: ${txt}\n✔ أُرسل إلى الكمبيوتر (معاينة).`);
                        setPreviewCmd("");
                      }}
                      className="inline-flex h-[34px] shrink-0 cursor-pointer items-center justify-center gap-1 rounded-xl bg-[#2563eb] px-2.5 text-[10px] font-bold text-white hover:bg-blue-500"
                    >
                      <Send className="h-3 w-3" />
                      إرسال
                    </button>
                  </div>
                  <div className="grid grid-cols-[1.5fr_1fr] gap-1.5">
                    <button
                      type="button"
                      onClick={() => {
                        const next = !previewMicOn;
                        setPreviewMicOn(next);
                        pushLog(
                          next
                            ? "● بدأ VoiceListenService — يستمر في الخلفية حتى تغلقه يدوياً."
                            : "⏹ تم إيقاف المايك يدوياً."
                        );
                      }}
                      className={`inline-flex cursor-pointer items-center justify-center gap-1 rounded-xl px-2 py-2 text-[10.5px] font-bold text-white ${
                        previewMicOn ? "bg-[#ef4444]" : "bg-[#3b82f6]"
                      }`}
                    >
                      {previewMicOn ? <MicOff className="h-3.5 w-3.5" /> : <Mic className="h-3.5 w-3.5" />}
                      {previewMicOn ? "إيقاف المايك" : "تشغيل المايك"}
                    </button>
                    <button
                      type="button"
                      onClick={() => simulateVoice("الغي اخر امر")}
                      className="inline-flex cursor-pointer items-center justify-center gap-1 rounded-xl bg-[#b45309] px-2 py-2 text-[10.5px] font-bold text-white"
                    >
                      <RotateCcw className="h-3.5 w-3.5" />
                      إلغاء آخر أمر
                    </button>
                  </div>
                </div>
              </div>
            ) : (
              <div dir="rtl" className="space-y-2 p-3 text-xs text-[#e2e8f0]">
                <p className="text-[10px] text-slate-400">{sharedStatus}</p>
                <textarea
                  rows={2}
                  value={clipInput}
                  onChange={(e) => setClipInput(e.target.value)}
                  placeholder="الصق نصاً هنا لإرساله إلى حافظة الكمبيوتر…"
                  className="w-full rounded-xl border border-slate-700 bg-[#131e33] p-2 text-right text-[11px] text-white placeholder-slate-400 outline-none focus:border-blue-400"
                />
                <div className="grid grid-cols-2 gap-1.5">
                  <button
                    type="button"
                    onClick={sendPreviewClip}
                    className="inline-flex cursor-pointer items-center justify-center gap-1 rounded-lg bg-[#3b82f6] px-2 py-1.5 text-[10.5px] font-bold text-white hover:bg-blue-500"
                  >
                    <ClipboardPaste className="h-3 w-3" />
                    إرسال النص
                  </button>
                  <button
                    type="button"
                    onClick={() => addPreviewAttachment("video.mp4", "🎬", "4.8 MB")}
                    className="inline-flex cursor-pointer items-center justify-center gap-1 rounded-lg bg-[#b45309] px-2 py-1.5 text-[10.5px] font-bold text-white hover:bg-amber-600"
                  >
                    <Paperclip className="h-3 w-3" />
                    إرفاق ملف/فيديو
                  </button>
                </div>

                <div className="max-h-[250px] space-y-1.5 overflow-y-auto pt-1">
                  {sharedPreview.map((item) => (
                    <div key={item.id} className="rounded-xl border border-[#22304a] bg-[#131e33] p-2 text-[10.5px]">
                      <div className="mb-1 flex items-center justify-between text-[9.5px] text-slate-400">
                        <span>{item.from === "phone" ? "📱 من الهاتف" : "💻 من الكمبيوتر"}</span>
                        <span>{item.time}</span>
                      </div>
                      {item.kind === "clip" ? (
                        <>
                          <p className="mb-1.5 break-words text-white">{item.text}</p>
                          <button
                            type="button"
                            onClick={() => {
                              if (item.text) handleCopy(`clip-${item.id}`, item.text);
                              setSharedStatus("✔ تم نسخ النص للحافظة (معاينة)");
                            }}
                            className="inline-flex w-full cursor-pointer items-center justify-center gap-1 rounded-lg bg-[#3b82f6] py-1 text-[10px] font-bold text-white"
                          >
                            <Copy className="h-3 w-3" />
                            نسخ للحافظة
                          </button>
                        </>
                      ) : (
                        <>
                          <p className="mb-1.5 truncate font-semibold text-[#93c5fd]">
                            {item.icon} {item.name} ({item.size})
                          </p>
                          <button
                            type="button"
                            onClick={() =>
                              setSharedStatus(`✔ تم الحفظ في Downloads/AssistantShared/${item.name} (معاينة)`)
                            }
                            className="inline-flex w-full cursor-pointer items-center justify-center gap-1 rounded-lg bg-[#0284c7] py-1 text-[10px] font-bold text-white"
                          >
                            <Download className="h-3 w-3" />
                            تنزيل وفتح
                          </button>
                        </>
                      )}
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>

          {/* Interactive Floating Mouse & Collapsible Keyboard Dock Preview */}
          {previewOverlayOn && (
            <div dir="rtl" className="w-full max-w-[260px]">
              <div className="mb-1.5 text-center text-[10.5px] font-medium text-sky-300">
                معاينة الزر العائم فوق التطبيقات الأخرى
              </div>
              {previewDockCollapsed ? (
                <div className="flex justify-center">
                  <button
                    type="button"
                    onClick={() => setPreviewDockCollapsed(false)}
                    className="inline-flex cursor-pointer items-center gap-2 rounded-full border border-blue-500/80 bg-[#0f172a]/95 px-4 py-2 text-xs font-bold text-white shadow-xl shadow-black/50"
                  >
                    <span>🖱</span>
                    <span>فتح الماوس العائم</span>
                  </button>
                </div>
              ) : (
                <div className="rounded-2xl border border-[#334155] bg-[#0b1220]/95 p-2.5 shadow-2xl shadow-black/60 backdrop-blur">
                  <div className="mb-2 flex items-center justify-between text-[10.5px] text-slate-400">
                    <span>⋮⋮ ماوس مساعدي</span>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={() => setPreviewDockCollapsed(true)}
                        className="cursor-pointer px-1 text-white hover:text-sky-300"
                        title="تصغير لأيقونة عائمة"
                      >
                        —
                      </button>
                      <button
                        type="button"
                        onClick={() => setPreviewOverlayOn(false)}
                        className="cursor-pointer px-1 text-red-400 hover:text-red-300"
                        title="إخفاء الماوس العائم"
                      >
                        ✕
                      </button>
                    </div>
                  </div>

                  {/* Left Click | Center Scroll Wheel | Right Click */}
                  <div className="mb-2 grid grid-cols-[1fr_44px_1fr] gap-1.5">
                    <button
                      type="button"
                      onClick={() => pushLog("🖱 كليك يسار (UDP 5052).")}
                      className="cursor-pointer rounded-xl border border-[#334155] bg-[#1e293b] py-3.5 text-[11px] font-bold text-white active:bg-blue-600"
                    >
                      يسار
                    </button>
                    <button
                      type="button"
                      onClick={() => pushLog("↕ تمرير بعجلة الماوس (معاينة).")}
                      className="flex cursor-pointer flex-col items-center justify-center rounded-xl border border-sky-400/70 bg-[#1e3a5f] py-1 text-[9.5px] leading-tight font-bold text-sky-200 active:bg-sky-600"
                      title="اسحب لأعلى أو أسفل للتمرير"
                    >
                      <span>▲</span>
                      <span>≡</span>
                      <span>▼</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => pushLog("🖱 كليك يمين (UDP 5052).")}
                      className="cursor-pointer rounded-xl border border-[#334155] bg-[#1e293b] py-3.5 text-[11px] font-bold text-white active:bg-blue-600"
                    >
                      يمين
                    </button>
                  </div>

                  {/* Thumb-Friendly Cursor Puck */}
                  <button
                    type="button"
                    onClick={() => pushLog("🖱 تحريك المؤشر بسلاسة / نقرة (معاينة).")}
                    className="mb-2 flex w-full cursor-pointer flex-col items-center justify-center rounded-2xl border border-blue-500/80 bg-[#162544] py-4 text-center transition-colors hover:bg-[#1e3a6e]"
                  >
                    <span className="text-[11px] font-bold text-blue-100">🖱 اسحب لتحريك المؤشر</span>
                    <span className="mt-0.5 text-[9.5px] text-slate-400">نقرة = يسار • نقرتان = فتح</span>
                  </button>

                  {/* Collapsible Keyboard Toggle */}
                  <button
                    type="button"
                    onClick={() => setPreviewKbOpen((v) => !v)}
                    className={`inline-flex w-full cursor-pointer items-center justify-center gap-1.5 rounded-xl border border-[#475569] py-1.5 text-[11px] font-bold text-white ${
                      previewKbOpen ? "bg-[#2563eb]" : "bg-[#1e293b]"
                    }`}
                  >
                    <Keyboard className="h-3.5 w-3.5" />
                    {previewKbOpen ? "إخفاء الكيبورد" : "كيبورد"}
                  </button>

                  {previewKbOpen && (
                    <div className="mt-2 space-y-1.5">
                      <input
                        type="text"
                        value={previewFloatText}
                        onChange={(e) => setPreviewFloatText(e.target.value)}
                        placeholder="اكتب للكمبيوتر (عربي/إنجليزي)…"
                        className="w-full rounded-lg border border-[#475569] bg-[#0f172a] px-2.5 py-1.5 text-right text-[11px] text-white placeholder-slate-500 outline-none focus:border-blue-400"
                      />
                      <div className="grid grid-cols-[1.5fr_0.75fr_0.75fr] gap-1">
                        <button
                          type="button"
                          onClick={() => {
                            if (!previewFloatText.trim()) return;
                            pushLog(`⌨ كُتب على الكمبيوتر: ${previewFloatText} (معاينة).`);
                            setPreviewFloatText("");
                          }}
                          className="cursor-pointer rounded-lg bg-[#059669] py-1 text-[10.5px] font-bold text-white"
                        >
                          إرسال
                        </button>
                        <button
                          type="button"
                          onClick={() => pushLog("⌨ ضغط Enter على الكمبيوتر.")}
                          className="cursor-pointer rounded-lg bg-[#334155] py-1 text-[11px] font-bold text-white"
                        >
                          ↵
                        </button>
                        <button
                          type="button"
                          onClick={() => pushLog("⌨ ضغط Backspace على الكمبيوتر.")}
                          className="cursor-pointer rounded-lg bg-[#334155] py-1 text-[11px] font-bold text-white"
                        >
                          ⌫
                        </button>
                      </div>
                      <div className="grid grid-cols-[1.5fr_0.75fr_0.75fr] gap-1">
                        <button
                          type="button"
                          onClick={() => pushLog("⌨ مسافة على الكمبيوتر.")}
                          className="cursor-pointer rounded-lg bg-[#1e293b] py-1 text-[10px] font-bold text-slate-200"
                        >
                          مسافة
                        </button>
                        <button
                          type="button"
                          onClick={() => pushLog("⌨ Tab على الكمبيوتر.")}
                          className="cursor-pointer rounded-lg bg-[#1e293b] py-1 text-[10px] font-bold text-slate-200"
                        >
                          Tab
                        </button>
                        <button
                          type="button"
                          onClick={() => pushLog("⌨ Esc على الكمبيوتر.")}
                          className="cursor-pointer rounded-lg bg-[#1e293b] py-1 text-[10px] font-bold text-slate-200"
                        >
                          Esc
                        </button>
                      </div>
                    </div>
                  )}
                </div>
              )}
            </div>
          )}
        </div>

        {/* Summary & Setup */}
        <div className="space-y-4">
          <div className="rounded-lg border border-slate-800 bg-[#0f172a] p-4">
            <div className="mb-3 flex items-center gap-2">
              <GitBranch className="h-4 w-4 text-blue-400" />
              <h3 className="text-sm font-bold text-white">تفاصيل الميزة المضافة</h3>
            </div>
            <ul className="space-y-2 text-xs leading-relaxed text-slate-300">
              {FIXES.map((item, i) => (
                <li key={i} className="flex items-start gap-2">
                  <span className="mt-0.5 text-emerald-400">✔</span>
                  <span>{item}</span>
                </li>
              ))}
            </ul>
          </div>

          <div className="rounded-lg border border-slate-800 bg-[#0f172a] p-4">
            <div className="mb-2 flex items-center gap-2">
              <FolderTree className="h-4 w-4 text-amber-400" />
              <h3 className="text-sm font-bold text-white">طريقة الاستخدام</h3>
            </div>
            <ol className="list-inside list-decimal space-y-1.5 text-xs leading-relaxed text-slate-300">
              <li>
                <strong>على الهاتف:</strong> افتح تبويب <strong>«📋 الحافظة والملفات»</strong> للصق النصوص وإرسالها أو إرفاق أي ملف/صورة/فيديو (تصل للكمبيوتر فوراً)، وستظهر عناصر الكمبيوتر تلقائياً للنسخ أو التنزيل.
              </li>
              <li>
                <strong>على الكمبيوتر:</strong> اضغط زر <strong>«📋 الحافظة والملفات»</strong> في أعلى واجهة <code dir="ltr" className="font-mono text-emerald-300">windows/assistant.py</code> للنسخ أو اللصق وإرفاق الملفات للهاتف أو فتح الملفات المستلمة.
              </li>
              <li>
                <strong>لبناء APK:</strong> ارفع <code dir="ltr" className="font-mono text-blue-300">.github/workflows/build.yml</code> ومجلد <code dir="ltr" className="font-mono text-blue-300">android/</code> إلى GitHub ثم شغّل <strong>Build APK</strong> من تبويب <strong>Actions</strong>.
              </li>
            </ol>
          </div>
        </div>
      </div>

      {/* File Browser */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-[310px_1fr]">
        <aside className="rounded-lg border border-slate-800 bg-[#0f172a] p-3">
          <div className="mb-2.5 border-b border-slate-800 pb-2 text-xs font-semibold text-slate-300">
            الملفات الجاهزة ({ANDROID_FILES.length})
          </div>
          <div className="space-y-1">
            {ANDROID_FILES.map((file) => {
              const active = file.path === activeFile.path;
              return (
                <button
                  key={file.path}
                  type="button"
                  onClick={() => setSelectedPath(file.path)}
                  className={`flex w-full cursor-pointer items-center justify-between gap-2 rounded-md px-2.5 py-2 text-left transition-colors ${
                    active
                      ? "bg-[#3b82f6]/15 text-blue-300 ring-1 ring-[#3b82f6]/40"
                      : "text-slate-300 hover:bg-[#1e293b]"
                  }`}
                >
                  <div className="flex min-w-0 items-center gap-2">
                    <FileCode2 className="h-3.5 w-3.5 shrink-0 text-blue-400" />
                    <span dir="ltr" className="truncate font-mono text-[11px]">
                      {file.path}
                    </span>
                  </div>
                  <span className="shrink-0 text-[10px] text-slate-500">
                    {file.lines}L
                  </span>
                </button>
              );
            })}
          </div>
        </aside>

        <section className="flex min-w-0 flex-col overflow-hidden rounded-lg border border-slate-800 bg-[#0f172a]">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-800 bg-[#1e293b]/80 px-4 py-2.5">
            <span dir="ltr" className="truncate font-mono text-xs font-semibold text-white">
              {activeFile.path}
            </span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => handleDownload(activeFile.path, activeFile.content)}
                className="inline-flex cursor-pointer items-center gap-1 rounded bg-emerald-600 px-2.5 py-1 text-xs font-semibold text-white transition-colors hover:bg-emerald-500"
              >
                <Download className="h-3.5 w-3.5" />
                تنزيل الملف
              </button>
              <button
                type="button"
                onClick={() => handleCopy(activeFile.path, activeFile.content)}
                className="inline-flex cursor-pointer items-center gap-1 rounded border border-slate-700 bg-[#0f172a] px-2.5 py-1 text-xs text-slate-300 transition-colors hover:border-slate-500 hover:text-white"
              >
                {copiedPath === activeFile.path ? (
                  <>
                    <Check className="h-3.5 w-3.5 text-emerald-400" />
                    تم النسخ
                  </>
                ) : (
                  <>
                    <Copy className="h-3.5 w-3.5" />
                    نسخ
                  </>
                )}
              </button>
            </div>
          </div>
          <div
            dir="ltr"
            className="max-h-[480px] overflow-auto bg-[#0b1120] py-3 font-mono text-[12px] leading-6"
          >
            <table className="w-full border-collapse">
              <tbody>
                {lines.map((line, i) => (
                  <tr key={i} className="hover:bg-slate-800/40">
                    <td className="w-10 select-none pr-3 pl-2 text-right align-top text-slate-600">
                      {i + 1}
                    </td>
                    <td className="pr-4 text-left whitespace-pre text-slate-200">
                      {line || " "}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      </div>
    </div>
  );
}
