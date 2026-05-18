import React, { useState } from "react";
import UploadForm from "../components/UploadForm";
import SummaryView from "../components/SummaryView";
import MedicineTable from "../components/MedicineTable";
import Chatbot from "../components/Chatbot";

export default function Home() {
  const [summary, setSummary] = useState("");
  const [medicines, setMedicines] = useState([]);
  const [patient, setPatient] = useState("");
  const [language, setLanguage] = useState("en");

  return (
    <div className="min-h-screen bg-[#eef4ff] font-sans text-slate-800">
      {/* Top Navbar */}
      <nav className="bg-white shadow-sm border-b border-slate-100 sticky top-0 z-50">
        <div className="max-w-7xl mx-auto px-6 h-20 flex items-center justify-between">
          <div className="flex items-center gap-4">
            <div className="h-11 w-11 rounded-2xl bg-gradient-to-br from-indigo-600 to-blue-500 flex items-center justify-center text-white shadow-md">
              <svg
                xmlns="http://www.w3.org/2000/svg"
                className="h-6 w-6"
                fill="none"
                viewBox="0 0 24 24"
                stroke="currentColor"
                strokeWidth={2}
              >
                <path
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  d="M19.428 15.428a2 2 0 00-1.022-.547l-2.384-.477a6 6 0 00-3.86.517l-.318.158a6 6 0 01-3.86.517L6.05 15.21a2 2 0 00-1.806.547M8 4h8l-1 1v5.172a2 2 0 00.586 1.414l5 5c1.26 1.26.367 3.414-1.415 3.414H4.828c-1.782 0-2.674-2.154-1.414-3.414l5-5A2 2 0 009 10.172V5L8 4z"
                />
              </svg>
            </div>

            <div>
              <h1 className="text-2xl font-extrabold text-slate-900">
                Smart Discharge Summary
              </h1>
              <p className="text-sm text-slate-500">
                Automated clinical summary generator
              </p>
            </div>
          </div>

          {/* Technology Badges */}
          <div className="hidden md:flex items-center gap-3">
            <span className="px-4 py-2 rounded-full bg-green-50 text-green-700 text-sm font-medium">
              OCR
            </span>
            <span className="px-4 py-2 rounded-full bg-blue-50 text-blue-700 text-sm font-medium">
              AI Summary
            </span>
            <span className="px-4 py-2 rounded-full bg-purple-50 text-purple-700 text-sm font-medium">
              Multilingual
            </span>
          </div>
        </div>
      </nav>

      {/* Hero Section */}
      <section className="max-w-7xl mx-auto px-6 pt-8">
        <div className="rounded-3xl bg-gradient-to-r from-indigo-600 via-blue-600 to-cyan-500 text-white p-8 md:p-10 shadow-xl">
          <div className="max-w-3xl">
            <h2 className="text-3xl md:text-4xl font-extrabold mb-4">
              Generate patient-friendly discharge summaries instantly
            </h2>

            <p className="text-blue-50 text-base md:text-lg leading-relaxed">
              Upload scanned or handwritten medical records and convert them
              into structured, readable, multilingual clinical summaries using
              OCR, AI-based summary generation, translation, and voice support.
            </p>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-4 mt-8">
            <div className="bg-white/15 backdrop-blur-md rounded-2xl p-4">
              <h3 className="font-bold text-lg">01</h3>
              <p className="text-sm text-blue-50 mt-1">
                Upload Medical Record
              </p>
            </div>

            <div className="bg-white/15 backdrop-blur-md rounded-2xl p-4">
              <h3 className="font-bold text-lg">02</h3>
              <p className="text-sm text-blue-50 mt-1">
                Extract & Process Text
              </p>
            </div>

            <div className="bg-white/15 backdrop-blur-md rounded-2xl p-4">
              <h3 className="font-bold text-lg">03</h3>
              <p className="text-sm text-blue-50 mt-1">
                Generate Summary
              </p>
            </div>
          </div>
        </div>
      </section>

      {/* Main Content */}
      <main className="max-w-7xl mx-auto px-6 py-8">
        <div className="grid lg:grid-cols-12 gap-8 items-start">
          {/* Left Section */}
          <div className="lg:col-span-8 space-y-8">
            {/* Upload Card */}
            <section className="bg-white rounded-3xl shadow-lg border border-slate-100 p-6 md:p-8">
              <div className="flex items-center justify-between mb-6">
                <div>
                  <h2 className="text-xl font-bold text-slate-900">
                    Upload & Generate
                  </h2>
                  <p className="text-sm text-slate-500 mt-1">
                    Enter patient name, upload document, select language, and
                    generate summary.
                  </p>
                </div>

                <div className="hidden md:flex h-12 w-12 rounded-2xl bg-indigo-50 text-indigo-600 items-center justify-center">
                  📄
                </div>
              </div>

              <UploadForm
                setSummary={setSummary}
                setMedicines={setMedicines}
                setPatient={setPatient}
                setLanguage={setLanguage}
              />
            </section>

            {/* Summary Section */}
            {(summary || medicines.length > 0) && (
              <section className="space-y-8">
                <SummaryView
                  summary={summary}
                  patient={patient}
                  language={language}
                />

                <MedicineTable medicines={medicines} />
              </section>
            )}

            {/* Empty State */}
            {!summary && medicines.length === 0 && (
              <section className="bg-white rounded-3xl shadow-sm border border-dashed border-slate-300 p-10 text-center">
                <div className="mx-auto h-16 w-16 rounded-3xl bg-blue-50 flex items-center justify-center text-3xl mb-4">
                  🏥
                </div>

                <h3 className="text-lg font-bold text-slate-800">
                  No summary generated yet
                </h3>

                <p className="text-slate-500 text-sm mt-2">
                  Upload a medical document and click Generate Summary to view
                  the clinical summary here.
                </p>
              </section>
            )}
          </div>

          {/* Right Chatbot Section */}
          <aside className="lg:col-span-4">
            <div className="sticky top-28 bg-white rounded-3xl shadow-xl border border-slate-100 overflow-hidden h-[650px] flex flex-col">
              <div className="px-6 py-5 bg-gradient-to-r from-indigo-600 to-blue-600 text-white">
                <h2 className="text-lg font-bold">Medical Assistant</h2>
                <p className="text-sm text-blue-100 mt-1">
                  Ask questions about the generated discharge summary.
                </p>
              </div>

              <div className="flex-1 min-h-0">
                <Chatbot language={language} resetKey={summary} />
              </div>
            </div>
          </aside>
        </div>
      </main>
    </div>
  );
}