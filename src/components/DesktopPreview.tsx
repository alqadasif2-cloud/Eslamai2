import React, { useState, useRef, useEffect } from "react";
import { Download, Info } from "lucide-react";
import { ANDROID_FILES } from "../data/androidFiles";

type LogTag = "you" | "info" | "ok" | "bad" | "warn";

interface LogEntry {
  id: number;
  text: string;
  tag: LogTag;
}

const DEFAULT_COMMANDS: Record<string, string> = {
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
};

const TAG_COLORS: Record<LogTag, string> = {
  you: "#93c5fd",
  info: "#e2e8f0",
  ok: "#22c55e",
  bad: "#ef4444",
  warn: "#eab308",
};

const STATUS_COLORS = {
  green: "#22c55e",
  yellow: "#eab308",
  red: "#ef4444",
};

export function DesktopPreview() {
  const commandNames = Object.keys(DEFAULT_COMMANDS);
  const [selectedCmd, setSelectedCmd] = useState<string>(commandNames[1]);
  const [inputValue, setInputValue] = useState("");
  const [statusText, setStatusText] = useState("جاهز");
  const [statusColor, setStatusColor] = useState(STATUS_COLORS.green);
  const [logs, setLogs] = useState<LogEntry[]>([
    {
      id: 1,
      text: "✔ استقبال الهاتف عبر Wi-Fi يعمل (المنفذ 5050 — معاينة فقط)",
      tag: "ok",
    },
    {
      id: 2,
      text: "✖ بلوتوث: يتطلب ويندوز 10 ومقبس AF_BLUETOOTH/RFCOMM",
      tag: "bad",
    },
    {
      id: 3,
      text: "IP الكمبيوتر: [يُعرض محلياً عند التشغيل] | الرمز السري: ••••••",
      tag: "info",
    },
    {
      id: 4,
      text: "جرّب: افتح المتصفح، أو: ابحث لي عن أخبار اليمن",
      tag: "info",
    },
  ]);

  const nextId = useRef(5);
  const logEndRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    logEndRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [logs]);

  const appendLog = (text: string, tag: LogTag = "info") => {
    const id = nextId.current++;
    setLogs((prev) => [...prev, { id, text, tag }]);
  };

  const setStatus = (text: string, color: string) => {
    setStatusText(text);
    setStatusColor(color);
  };

  const explainCommand = (raw: string) => {
    const text = raw.trim();
    if (!text) return;
    appendLog(`أنت: ${text}`, "you");

    const matchedKey = commandNames.find(
      (name) => name.toLowerCase() === text.toLowerCase()
    );

    if (matchedKey) {
      const cmd = DEFAULT_COMMANDS[matchedKey];
      if (cmd === "@phone") {
        appendLog(
          "معاينة فقط: يستدعي connect_phone() لفتح WOMicClient.exe ثم انتظار 20 ثانية وتفعيل المايك.",
          "warn"
        );
      } else {
        appendLog(
          `معاينة فقط: ينفّذ على ويندوز الأمر → ${cmd}`,
          "ok"
        );
      }
      setStatus("معاينة أمر محفوظ", STATUS_COLORS.green);
      return;
    }

    if (/^\s*ابحث\s+/.test(text)) {
      appendLog(
        "معاينة فقط: يفتح Google Search عبر webbrowser.open() في جهاز ويندوز.",
        "ok"
      );
      setStatus("معاينة بحث", STATUS_COLORS.green);
      return;
    }

    if (/^\s*(?:اكتب|نفذ)\s+/.test(text)) {
      appendLog(
        "معاينة فقط: يفتح نافذة CMD بعنوان AI-CMD ويكتب الأمر داخلها عبر PostMessageW.",
        "warn"
      );
      setStatus("معاينة أمر CMD", STATUS_COLORS.yellow);
      return;
    }

    appendLog(
      "معاينة فقط: يُرسل النص إلى ask_ai() عبر api.unorouter.com ثم يعيد JSON ({action, value, reply}). لم تُرسل أي طلبات فعلية من المعاينة.",
      "warn"
    );
    setStatus("وضع المعاينة", STATUS_COLORS.yellow);
  };

  const handleSend = (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    if (!inputValue.trim()) return;
    explainCommand(inputValue);
    setInputValue("");
  };

  const handleRunSelected = () => {
    if (selectedCmd) explainCommand(selectedCmd);
  };

  const handleAddPreview = () => {
    appendLog(
      "معاينة فقط: يفتح نافذتي simpledialog.askstring لإضافة عبارة وأمر وحفظهما في commands.json.",
      "info"
    );
    setStatus("قراءة فقط", STATUS_COLORS.yellow);
  };

  const handleRemovePreview = () => {
    if (selectedCmd && selectedCmd in DEFAULT_COMMANDS) {
      appendLog("✖ الأوامر الافتراضية لا تُحذف (نفس سلوك السطر 354 من assistant.py)", "bad");
      setStatus("غير مسموح", STATUS_COLORS.red);
    }
  };

  const handleTestAI = () => {
    explainCommand("قل لي مرحبا");
  };

  const handleTestMic = () => {
    appendLog(
      "معاينة فقط: يحدد نوع المايك عبر sounddevice و WASAPI ثم يسجل 3 ثوانٍ لقياس مستوى الصوت.",
      "warn"
    );
    setStatus("يتطلب مايك محلي وويندوز", STATUS_COLORS.yellow);
  };

  const handleListen = () => {
    appendLog(
      "معاينة فقط: يشغل خيط listen_loop() باستخدام sounddevice و SpeechRecognition (Google ar-SA).",
      "warn"
    );
    setStatus("الاستماع غير نشط في المعاينة", STATUS_COLORS.yellow);
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-blue-500/20 bg-blue-500/10 px-4 py-3 text-sm text-blue-200">
        <div className="flex items-start gap-2.5">
          <Info className="mt-0.5 h-4 w-4 shrink-0 text-blue-400" />
          <p>
            هذه <span className="font-semibold text-white">معاينة مرئية طبق الأصل</span> لواجهة
            سطح المكتب المصممة بـ <code className="rounded bg-[#0f172a] px-1.5 py-0.5 text-xs">Tkinter</code>{" "}
            في ملف <code className="rounded bg-[#0f172a] px-1.5 py-0.5 text-xs">assistant.py</code>{" "}
            (نفس الألوان والأزرار وقائمة الأوامر الافتراضية). لم يتم تنفيذ أي أوامر ويندوز أو استدعاءات خارجية، ولم تُمس ملفات المستودع.
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            const py = ANDROID_FILES.find((f) => f.path === "windows/assistant.py");
            if (!py) return;
            const blob = new Blob([py.content], { type: "text/x-python;charset=utf-8" });
            const url = URL.createObjectURL(blob);
            const a = document.createElement("a");
            a.href = url;
            a.download = "assistant.py";
            document.body.appendChild(a);
            a.click();
            a.remove();
            setTimeout(() => URL.revokeObjectURL(url), 1000);
          }}
          className="inline-flex shrink-0 cursor-pointer items-center gap-1.5 rounded-md bg-emerald-600 px-3 py-2 text-xs font-semibold text-white transition-colors hover:bg-emerald-500"
        >
          <Download className="h-3.5 w-3.5" />
          تنزيل السكربت (assistant.py)
        </button>
      </div>

      {/* Faithful Tkinter Window Mockup (820x560 proportions) */}
      <div className="mx-auto w-full max-w-[880px] overflow-hidden rounded-lg border border-slate-700/80 shadow-2xl shadow-black/50">
        {/* Windows-style Title Bar */}
        <div
          dir="ltr"
          className="flex h-9 items-center justify-between border-b border-slate-800 bg-[#0b1120] px-3 text-xs text-slate-300 select-none"
        >
          <div className="flex items-center gap-2">
            <span className="inline-block h-2.5 w-2.5 rounded-sm bg-[#3b82f6]" />
            <span dir="rtl" className="font-medium text-slate-200">
              المساعد الذكي
            </span>
            <span className="text-slate-500">— assistant.py (820×560)</span>
          </div>
          <div className="flex items-center gap-3 text-slate-500">
            <span className="text-sm leading-none">─</span>
            <span className="text-[11px] leading-none">□</span>
            <span className="text-sm leading-none">×</span>
          </div>
        </div>

        {/* Root Container: BG = #0f172a */}
        <div className="flex min-h-[524px] flex-col bg-[#0f172a] text-[#e2e8f0]">
          {/* Top Bar: CARD = #1e293b */}
          <div className="flex items-center justify-between bg-[#1e293b] px-4 py-2.5">
            <div className="text-[18px] font-bold tracking-tight text-[#e2e8f0]">
              ✦ المساعد الذكي
            </div>
            <div
              className="text-[13px] font-medium"
              style={{ color: statusColor }}
            >
              ● {statusText}
            </div>
          </div>

          {/* Middle Body: Right Panel (Commands & Buttons) + Left ScrolledText Log */}
          <div className="flex flex-1 flex-col md:flex-row">
            {/* Right Panel (RTL start) */}
            <aside className="flex w-full flex-col bg-[#0f172a] p-2.5 md:w-[228px] md:shrink-0">
              {/* Listbox: CARD = #1e293b */}
              <div className="mb-1.5 flex-1 overflow-y-auto rounded-[2px] bg-[#1e293b] p-1 md:max-h-[270px]">
                {commandNames.map((name) => {
                  const isSelected = name === selectedCmd;
                  return (
                    <button
                      key={name}
                      type="button"
                      onClick={() => setSelectedCmd(name)}
                      onDoubleClick={() => explainCommand(name)}
                      title={DEFAULT_COMMANDS[name]}
                      className={`block w-full cursor-pointer px-2.5 py-1 text-right text-[13px] transition-colors ${
                        isSelected
                          ? "bg-[#3b82f6] text-white"
                          : "text-[#e2e8f0] hover:bg-slate-700/70"
                      }`}
                    >
                      {name}
                    </button>
                  );
                })}
              </div>

              {/* 5 Action Buttons in exact order of assistant.py lines 590-592 */}
              <div className="flex flex-col gap-1">
                <button
                  type="button"
                  onClick={handleRunSelected}
                  className="w-full cursor-pointer bg-[#1e293b] px-3 py-1.5 text-center text-[13px] font-bold text-white transition-colors hover:bg-[#3b82f6]"
                >
                  ▶ تشغيل
                </button>
                <button
                  type="button"
                  onClick={handleAddPreview}
                  className="w-full cursor-pointer bg-[#1e293b] px-3 py-1.5 text-center text-[13px] font-bold text-white transition-colors hover:bg-[#3b82f6]"
                >
                  ＋ إضافة أمر
                </button>
                <button
                  type="button"
                  onClick={handleRemovePreview}
                  className="w-full cursor-pointer bg-[#1e293b] px-3 py-1.5 text-center text-[13px] font-bold text-white transition-colors hover:bg-[#3b82f6]"
                >
                  🗑 حذف
                </button>
                <button
                  type="button"
                  onClick={handleTestAI}
                  className="w-full cursor-pointer bg-[#1e293b] px-3 py-1.5 text-center text-[13px] font-bold text-white transition-colors hover:bg-[#3b82f6]"
                >
                  ⚡ اختبار الذكاء
                </button>
                <button
                  type="button"
                  onClick={handleTestMic}
                  className="w-full cursor-pointer bg-[#1e293b] px-3 py-1.5 text-center text-[13px] font-bold text-white transition-colors hover:bg-[#3b82f6]"
                >
                  🎙 فحص المايك
                </button>
              </div>
            </aside>

            {/* ScrolledText Log Area */}
            <div className="flex min-h-[240px] flex-1 flex-col justify-start overflow-y-auto border-t border-slate-800/80 bg-[#0f172a] p-4 md:border-t-0 md:border-r md:border-slate-800/70">
              <div className="space-y-2.5 text-[15px] leading-relaxed">
                {logs.map((entry) => (
                  <p
                    key={entry.id}
                    className="text-right break-words"
                    style={{ color: TAG_COLORS[entry.tag] }}
                  >
                    {entry.text}
                  </p>
                ))}
                <div ref={logEndRef} />
              </div>
            </div>
          </div>

          {/* Bottom Bar (matches assistant.py lines 578-586: entry right, send + mic left) */}
          <form
            onSubmit={handleSend}
            className="flex flex-wrap items-center gap-2 border-t border-slate-800/70 bg-[#0f172a] px-3 py-2.5 sm:flex-nowrap"
          >
            <input
              type="text"
              value={inputValue}
              onChange={(e) => setInputValue(e.target.value)}
              placeholder="اكتب أمراً لتجربة وصفه في المعاينة..."
              className="min-w-0 flex-1 bg-[#1e293b] px-3 py-2 text-right text-[15px] text-[#e2e8f0] placeholder-slate-400 outline-none focus:ring-1 focus:ring-[#3b82f6]"
            />
            <button
              type="submit"
              className="cursor-pointer bg-[#3b82f6] px-4 py-2 text-[13px] font-bold text-white transition-colors hover:bg-blue-500"
            >
              إرسال
            </button>
            <button
              type="button"
              onClick={handleListen}
              className="cursor-pointer bg-[#3b82f6] px-4 py-2 text-[13px] font-bold text-white transition-colors hover:bg-blue-500"
            >
              🎤 تشغيل الاستماع
            </button>
          </form>
        </div>
      </div>

      {/* Selected command inspector bar */}
      {selectedCmd && (
        <div className="mx-auto flex max-w-[880px] flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-800 bg-[#0f172a] px-4 py-2.5 text-xs">
          <span className="text-slate-400">
            الأمر المحدد في القائمة:{" "}
            <strong className="text-[#e2e8f0]">{selectedCmd}</strong>
          </span>
          <code
            dir="ltr"
            className="rounded bg-[#1e293b] px-2.5 py-1 text-blue-300"
          >
            {DEFAULT_COMMANDS[selectedCmd]}
          </code>
        </div>
      )}
    </div>
  );
}
