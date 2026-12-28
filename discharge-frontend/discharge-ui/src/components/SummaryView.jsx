import React, { useState } from "react";
import { API_BASE } from "../config";
import {
  speakText,
  stopSpeech,
  getVoiceLang,
  playAIVoice,
} from "../utils/voice";

export default function SummaryView({ summary, patient, language }) {
  const [isDownloading, setIsDownloading] = useState(false);

  if (!summary) return null;

  // Remove markdown symbols like **Heading**, *text*, # heading, and backticks
  const cleanSummary = summary
    .replace(/\*\*/g, "")
    .replace(/`/g, "")
    .replace(/^#+\s?/gm, "")
    .replace(/\*/g, "")
    .trim();

  // Patient name from textbox
  const patientName = patient?.trim() || "Patient";

  // This is what will be shown and spoken
  const displaySummary = `Patient Name: ${patientName}\n\n${cleanSummary}`;

  const handleDownload = async () => {
    setIsDownloading(true);

    try {
      const response = await fetch(
        `${API_BASE}/download/${encodeURIComponent(patientName)}`
      );

      if (!response.ok) throw new Error("Download failed");

      const blob = await response.blob();
      const url = window.URL.createObjectURL(blob);
      const link = document.createElement("a");

      link.href = url;
      link.setAttribute("download", `discharge_${patientName}.pdf`);

      document.body.appendChild(link);
      link.click();
      document.body.removeChild(link);

      window.URL.revokeObjectURL(url);
    } catch (error) {
      alert("Error: " + error.message);
    } finally {
      setIsDownloading(false);
    }
  };

  return (
    <div className="bg-white rounded-2xl shadow-lg p-6 mb-8">
      <div className="flex flex-col md:flex-row md:justify-between md:items-center gap-4 mb-4 pb-4 border-b border-slate-100">
        <div>
          <h3 className="text-xl font-bold text-slate-800">
            Clinical Summary
          </h3>

          <p className="text-sm text-slate-500 mt-1">
            Patient Name:{" "}
            <span className="font-semibold text-indigo-700">
              {patientName}
            </span>
          </p>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            onClick={() => speakText(displaySummary, getVoiceLang(language))}
            className="px-4 py-2 rounded-lg bg-green-50 text-green-700"
          >
            🔊 Listen
          </button>

          <button
            onClick={() => playAIVoice(displaySummary, language)}
            className="px-4 py-2 rounded-lg bg-blue-50 text-blue-700"
          >
            🤖 AI Voice
          </button>

          <button
            onClick={stopSpeech}
            className="px-4 py-2 rounded-lg bg-red-50 text-red-700"
          >
            ⏹ Stop
          </button>

          <button
            onClick={handleDownload}
            disabled={isDownloading}
            className="px-5 py-2.5 rounded-lg font-semibold bg-indigo-50 text-indigo-700 disabled:opacity-60"
          >
            {isDownloading ? "Generating..." : "Download PDF"}
          </button>
        </div>
      </div>

      <div className="bg-slate-50/50 p-6 rounded-xl">
        <pre className="whitespace-pre-wrap font-sans text-slate-700 leading-relaxed">
          {displaySummary}
        </pre>
      </div>
    </div>
  );
}