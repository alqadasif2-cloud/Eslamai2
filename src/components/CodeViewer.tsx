import React, { useMemo, useState } from "react";
import {
  FileCode2,
  FileText,
  Terminal,
  Search,
  Copy,
  Check,
  ShieldAlert,
  Lock,
} from "lucide-react";
import { REPO_FILES, RepoFile } from "../data/repoFiles";

function FileIcon({ file }: { file: RepoFile }) {
  if (file.language === "python") {
    return <FileCode2 className="h-4 w-4 shrink-0 text-blue-400" />;
  }
  if (file.language === "batch") {
    return <Terminal className="h-4 w-4 shrink-0 text-amber-400" />;
  }
  return <FileText className="h-4 w-4 shrink-0 text-slate-400" />;
}

function formatBytes(bytes: number) {
  if (bytes < 1024) return `${bytes} B`;
  return `${(bytes / 1024).toFixed(1)} KB`;
}

export function CodeViewer() {
  const [activeFileName, setActiveFileName] = useState<string>("assistant.py");
  const [searchQuery, setSearchQuery] = useState("");
  const [copied, setCopied] = useState(false);

  const activeFile = useMemo(
    () => REPO_FILES.find((f) => f.name === activeFileName) ?? REPO_FILES[0],
    [activeFileName]
  );

  const lines = useMemo(() => activeFile.content.split("\n"), [activeFile]);

  const matchCount = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q) return 0;
    return lines.filter((line) => line.toLowerCase().includes(q)).length;
  }, [lines, searchQuery]);

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(activeFile.content);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {
      // Clipboard may be blocked in restricted iframe contexts
    }
  };

  return (
    <div className="grid grid-cols-1 gap-4 lg:grid-cols-[260px_1fr]">
      {/* File List Sidebar */}
      <aside className="rounded-lg border border-slate-800 bg-[#0f172a] p-3">
        <div className="mb-3 flex items-center justify-between border-b border-slate-800 pb-2">
          <span className="text-xs font-semibold text-slate-300">
            ملفات المستودع ({REPO_FILES.length})
          </span>
          <span className="inline-flex items-center gap-1 rounded bg-slate-800 px-1.5 py-0.5 text-[11px] text-slate-400">
            <Lock className="h-3 w-3" />
            قراءة فقط
          </span>
        </div>

        <div className="space-y-1">
          {REPO_FILES.map((file) => {
            const active = file.name === activeFile.name;
            return (
              <button
                key={file.name}
                type="button"
                onClick={() => {
                  setActiveFileName(file.name);
                  setSearchQuery("");
                }}
                className={`flex w-full cursor-pointer items-center justify-between rounded-md px-2.5 py-2 text-left transition-colors ${
                  active
                    ? "bg-[#3b82f6]/15 text-blue-300 ring-1 ring-[#3b82f6]/40"
                    : "text-slate-300 hover:bg-[#1e293b]"
                }`}
              >
                <div className="flex min-w-0 items-center gap-2">
                  <FileIcon file={file} />
                  <span dir="ltr" className="truncate font-mono text-xs">
                    {file.name}
                  </span>
                </div>
                <span className="shrink-0 text-[11px] text-slate-500">
                  {file.lines}L
                </span>
              </button>
            );
          })}
        </div>

        <p className="mt-4 border-t border-slate-800 pt-3 text-xs leading-relaxed text-slate-400">
          {activeFile.description}
        </p>
      </aside>

      {/* Code Panel */}
      <section className="flex min-w-0 flex-col overflow-hidden rounded-lg border border-slate-800 bg-[#0f172a]">
        {/* Toolbar */}
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-800 bg-[#1e293b]/80 px-4 py-2.5">
          <div className="flex items-center gap-2.5">
            <FileIcon file={activeFile} />
            <span dir="ltr" className="font-mono text-sm font-semibold text-white">
              {activeFile.name}
            </span>
            <span className="text-xs text-slate-400">
              {activeFile.lines} سطر · {formatBytes(activeFile.bytes)}
            </span>
          </div>

          <div className="flex items-center gap-2">
            <div className="relative">
              <Search className="pointer-events-none absolute top-1/2 right-2.5 h-3.5 w-3.5 -translate-y-1/2 text-slate-400" />
              <input
                type="text"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="بحث داخل الملف..."
                className="w-40 rounded border border-slate-700 bg-[#0f172a] py-1 pr-8 pl-2 text-xs text-slate-200 placeholder-slate-500 outline-none focus:border-[#3b82f6] sm:w-48"
              />
            </div>
            {searchQuery.trim() && (
              <span className="text-xs text-blue-300">{matchCount} تطابق</span>
            )}
            <button
              type="button"
              onClick={handleCopy}
              className="inline-flex cursor-pointer items-center gap-1 rounded border border-slate-700 bg-[#0f172a] px-2.5 py-1 text-xs text-slate-300 transition-colors hover:border-slate-500 hover:text-white"
            >
              {copied ? (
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

        {/* Security masking banner */}
        {activeFile.redactedSecrets > 0 && (
          <div className="flex items-center gap-2 border-b border-amber-500/20 bg-amber-500/10 px-4 py-2 text-xs text-amber-200">
            <ShieldAlert className="h-4 w-4 shrink-0 text-amber-400" />
            <span>
              تم إخفاء {activeFile.redactedSecrets} مفتاح API في العرض فقط لحمايتك — لم يُعدَّل أي حرف في المستودع الأصلي.
            </span>
          </div>
        )}

        {/* Code Lines */}
        <div
          dir="ltr"
          className="max-h-[620px] overflow-auto bg-[#0b1120] py-3 font-mono text-[12.5px] leading-6"
        >
          <table className="w-full border-collapse">
            <tbody>
              {lines.map((line, index) => {
                const lineNum = index + 1;
                const q = searchQuery.trim().toLowerCase();
                const isMatch = q.length > 0 && line.toLowerCase().includes(q);
                return (
                  <tr
                    key={lineNum}
                    className={
                      isMatch
                        ? "bg-amber-500/15"
                        : "hover:bg-slate-800/40"
                    }
                  >
                    <td className="w-12 select-none pr-4 pl-3 text-right align-top text-slate-600">
                      {lineNum}
                    </td>
                    <td className="pr-4 text-left whitespace-pre text-slate-200">
                      {line || " "}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
