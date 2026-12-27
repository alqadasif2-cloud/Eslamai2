import React from "react";
import {
  Monitor,
  Mic,
  Wifi,
  Sparkles,
  Package,
  ShieldAlert,
  ExternalLink,
} from "lucide-react";
import { REPO_META, REPO_FILES } from "../data/repoFiles";

export function ProjectOverview() {
  return (
    <div className="space-y-6">
      {/* Top summary card */}
      <div className="rounded-lg border border-slate-800 bg-[#0f172a] p-5">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="space-y-1.5">
            <h2 className="text-lg font-bold text-white">
              نظرة عامة على مشروع Eslamai
            </h2>
            <p className="max-w-2xl text-sm leading-relaxed text-slate-300">
              برنامج سطح مكتب لنظام <strong className="text-white">Windows 10</strong> مكتوب
              بلغة Python وواجهة <strong className="text-white">Tkinter</strong>. يتيح تنفيذ
              أوامر صوتية أو نصية بالعربية، فتح البرامج والروابط، تشغيل سكربتات Python
              والكتابة داخل نافذة CMD، مع خادم لاستقبال الأوامر من الهاتف عبر Wi-Fi أو Bluetooth.
            </p>
          </div>
          <a
            href={REPO_META.url}
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 rounded-md border border-slate-700 bg-[#1e293b] px-3 py-2 text-xs font-medium text-slate-200 transition-colors hover:border-[#3b82f6] hover:text-white"
          >
            <ExternalLink className="h-3.5 w-3.5" />
            فتح المستودع على GitHub
          </a>
        </div>

        <div className="mt-5 grid grid-cols-2 gap-3 sm:grid-cols-4">
          <div className="rounded-md border border-slate-800 bg-[#1e293b]/50 p-3">
            <div className="text-xs text-slate-400">عدد الملفات</div>
            <div className="mt-1 text-lg font-bold text-white">{REPO_FILES.length}</div>
          </div>
          <div className="rounded-md border border-slate-800 bg-[#1e293b]/50 p-3">
            <div className="text-xs text-slate-400">إجمالي الأسطر</div>
            <div className="mt-1 text-lg font-bold text-white">{REPO_META.totalLines}</div>
          </div>
          <div className="rounded-md border border-slate-800 bg-[#1e293b]/50 p-3">
            <div className="text-xs text-slate-400">الفرع / Commit</div>
            <div dir="ltr" className="mt-1 text-right font-mono text-sm font-bold text-blue-300">
              {REPO_META.branch} · {REPO_META.commit}
            </div>
          </div>
          <div className="rounded-md border border-slate-800 bg-[#1e293b]/50 p-3">
            <div className="text-xs text-slate-400">المنصة المستهدفة</div>
            <div className="mt-1 text-sm font-bold text-emerald-400">Windows Desktop</div>
          </div>
        </div>
      </div>

      {/* Capabilities grid */}
      <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
        <div className="rounded-lg border border-slate-800 bg-[#0f172a] p-4">
          <div className="mb-2 flex items-center gap-2 text-blue-400">
            <Monitor className="h-4 w-4" />
            <h3 className="text-sm font-bold text-white">الواجهة والتحكم بالنظام</h3>
          </div>
          <ul className="space-y-1.5 text-sm text-slate-300">
            <li>• واجهة Tkinter داكنة بحجم 820×560 مع 13 أمراً افتراضياً.</li>
            <li>• حفظ الإعدادات والأوامر المخصصة في <code className="text-xs text-blue-300">config.json</code> و <code className="text-xs text-blue-300">commands.json</code>.</li>
            <li>• يعتمد على <code className="text-xs text-blue-300">ctypes.windll.user32</code> و <code className="text-xs text-blue-300">os.startfile</code> و <code className="text-xs text-blue-300">conhost.exe cmd</code>.</li>
          </ul>
        </div>

        <div className="rounded-lg border border-slate-800 bg-[#0f172a] p-4">
          <div className="mb-2 flex items-center gap-2 text-emerald-400">
            <Mic className="h-4 w-4" />
            <h3 className="text-sm font-bold text-white">الصوت والمايك</h3>
          </div>
          <ul className="space-y-1.5 text-sm text-slate-300">
            <li>• تسجيل الصوت عبر <code className="text-xs text-emerald-300">sounddevice</code> مع كشف مستوى الصوت والسكوت.</li>
            <li>• تحويل الكلام لنص عربي عبر <code className="text-xs text-emerald-300">SpeechRecognition (ar-SA)</code>.</li>
            <li>• دعم الاتصال بـ <strong className="text-white">WO Mic</strong> لاستخدام مايك الهاتف.</li>
          </ul>
        </div>

        <div className="rounded-lg border border-slate-800 bg-[#0f172a] p-4">
          <div className="mb-2 flex items-center gap-2 text-amber-400">
            <Sparkles className="h-4 w-4" />
            <h3 className="text-sm font-bold text-white">الذكاء الاصطناعي والأوامر</h3>
          </div>
          <ul className="space-y-1.5 text-sm text-slate-300">
            <li>• يتصل بـ <code dir="ltr" className="text-xs text-amber-300">https://api.unorouter.com/v1</code> ويجلب النماذج المجانية.</li>
            <li>• يرسل قائمة النوافذ المفتوحة وأحدث 30 سكربت Python كسياق.</li>
            <li>• يطلب تحذيراً قبل الأوامر الخطرة عبر نمط <code className="text-xs text-amber-300">DANGER</code>.</li>
          </ul>
        </div>

        <div className="rounded-lg border border-slate-800 bg-[#0f172a] p-4">
          <div className="mb-2 flex items-center gap-2 text-sky-400">
            <Wifi className="h-4 w-4" />
            <h3 className="text-sm font-bold text-white">استقبال أوامر الهاتف</h3>
          </div>
          <ul className="space-y-1.5 text-sm text-slate-300">
            <li>• خادم TCP عبر Wi-Fi على المنفذ <code className="text-xs text-sky-300">5050</code> برمز سري من 6 أرقام.</li>
            <li>• اكتشاف تلقائي عبر UDP على المنفذ <code className="text-xs text-sky-300">5051</code> (<code className="text-xs">AI-ASSISTANT?</code>).</li>
            <li>• خادم Bluetooth RFCOMM على القناة <code className="text-xs text-sky-300">4</code> مع قفل بعد 5 محاولات خاطئة.</li>
          </ul>
        </div>
      </div>

      {/* Dependencies & build */}
      <div className="rounded-lg border border-slate-800 bg-[#0f172a] p-4">
        <div className="mb-3 flex items-center gap-2">
          <Package className="h-4 w-4 text-slate-300" />
          <h3 className="text-sm font-bold text-white">المكتبات والتشغيل (requirements.txt / .bat)</h3>
        </div>
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
          <div className="rounded border border-slate-800 bg-[#1e293b]/50 p-3 text-xs">
            <div className="font-mono font-semibold text-blue-300">requirements.txt</div>
            <p className="mt-1 font-mono text-slate-300">requests, SpeechRecognition, sounddevice</p>
          </div>
          <div className="rounded border border-slate-800 bg-[#1e293b]/50 p-3 text-xs">
            <div className="font-mono font-semibold text-amber-300">run.bat</div>
            <p className="mt-1 text-slate-300">يثبت المكتبات ويشغّل <code className="font-mono">python assistant.py</code></p>
          </div>
          <div className="rounded border border-slate-800 bg-[#1e293b]/50 p-3 text-xs">
            <div className="font-mono font-semibold text-emerald-300">build_exe.bat</div>
            <p className="mt-1 text-slate-300">يبني ملف <code className="font-mono">Assistant.exe</code> عبر PyInstaller</p>
          </div>
        </div>
      </div>

      {/* Security Notice */}
      <div className="flex items-start gap-3 rounded-lg border border-amber-500/30 bg-amber-500/10 p-4 text-sm text-amber-100">
        <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-amber-400" />
        <div className="space-y-1">
          <h4 className="font-bold text-amber-300">تنبيه أمني (دون أي تعديل على ملفاتك)</h4>
          <p className="text-xs leading-relaxed text-amber-100/90">
            يوجد مفتاحا API مكتوبان مباشرة داخل المتغير <code className="rounded bg-black/30 px-1 font-mono">KEYS</code> في
            السطرين 12–13 من <code className="rounded bg-black/30 px-1 font-mono">assistant.py</code>.
            تم إخفاؤهما في عارض الكود هنا فقط، لكنهما لا يزالان ظاهرين في المستودع العام على GitHub. يُنصح بإلغائهما واستبدالهما بمتغيرات بيئة عندما تقرر تعديل المشروع.
          </p>
        </div>
      </div>
    </div>
  );
}
