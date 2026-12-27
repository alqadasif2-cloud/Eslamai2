/**
 * @license
 * SPDX-License-Identifier: Apache-2.0
 */

import React, { useState } from "react";
import { Monitor, FolderCode, Info, ExternalLink, Smartphone } from "lucide-react";
import { DesktopPreview } from "./components/DesktopPreview";
import { CodeViewer } from "./components/CodeViewer";
import { ProjectOverview } from "./components/ProjectOverview";
import { AndroidAppTab } from "./components/AndroidAppTab";
import { REPO_META } from "./data/repoFiles";

type TabId = "preview" | "files" | "overview" | "apk";

export default function App() {
  const [activeTab, setActiveTab] = useState<TabId>("apk");

  return (
    <div dir="rtl" className="min-h-screen bg-[#0b1220] text-[#e2e8f0]">
      {/* App Header */}
      <header className="sticky top-0 z-10 border-b border-slate-800 bg-[#0f172a]/95 backdrop-blur">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-3 px-4 py-3">
          <div className="flex items-center gap-3">
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-[#3b82f6] text-lg font-bold text-white shadow-sm">
              ✦
            </div>
            <div>
              <h1 className="text-base font-bold text-white leading-tight">
                المساعد الذكي — Eslamai
              </h1>
              <div className="flex items-center gap-2 text-xs text-slate-400">
                <span dir="ltr" className="font-mono">
                  {REPO_META.owner}/{REPO_META.name}
                </span>
                <span>·</span>
                <span className="text-emerald-400">قراءة فقط</span>
              </div>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <nav className="flex flex-wrap items-center gap-1 rounded-lg border border-slate-800 bg-[#0b1220] p-1">
              <button
                type="button"
                onClick={() => setActiveTab("apk")}
                className={`inline-flex cursor-pointer items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium transition-colors ${
                  activeTab === "apk"
                    ? "bg-[#3b82f6] text-white"
                    : "text-slate-300 hover:bg-[#1e293b]"
                }`}
              >
                <Smartphone className="h-3.5 w-3.5" />
                بناء APK
              </button>
              <button
                type="button"
                onClick={() => setActiveTab("preview")}
                className={`inline-flex cursor-pointer items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium transition-colors ${
                  activeTab === "preview"
                    ? "bg-[#3b82f6] text-white"
                    : "text-slate-300 hover:bg-[#1e293b]"
                }`}
              >
                <Monitor className="h-3.5 w-3.5" />
                معاينة الواجهة
              </button>
              <button
                type="button"
                onClick={() => setActiveTab("files")}
                className={`inline-flex cursor-pointer items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium transition-colors ${
                  activeTab === "files"
                    ? "bg-[#3b82f6] text-white"
                    : "text-slate-300 hover:bg-[#1e293b]"
                }`}
              >
                <FolderCode className="h-3.5 w-3.5" />
                ملفات المستودع
              </button>
              <button
                type="button"
                onClick={() => setActiveTab("overview")}
                className={`inline-flex cursor-pointer items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium transition-colors ${
                  activeTab === "overview"
                    ? "bg-[#3b82f6] text-white"
                    : "text-slate-300 hover:bg-[#1e293b]"
                }`}
              >
                <Info className="h-3.5 w-3.5" />
                ملخص المشروع
              </button>
            </nav>

            <a
              href={REPO_META.url}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 rounded-md border border-slate-700 bg-[#1e293b] px-2.5 py-2 text-xs text-slate-200 transition-colors hover:border-[#3b82f6] hover:text-white"
              title="فتح المستودع على GitHub"
            >
              <ExternalLink className="h-3.5 w-3.5" />
              <span className="hidden sm:inline">GitHub</span>
            </a>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="mx-auto max-w-6xl px-4 py-6">
        {activeTab === "apk" && <AndroidAppTab />}
        {activeTab === "preview" && <DesktopPreview />}
        {activeTab === "files" && <CodeViewer />}
        {activeTab === "overview" && <ProjectOverview />}
      </main>
    </div>
  );
}
