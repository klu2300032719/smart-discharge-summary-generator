import React, { useEffect, useState } from "react";
import { startListening } from "../utils/speech"; // single mic
import { playAIVoice, stopSpeech } from "../utils/voice";
import { askChatbot } from "../api/api";

export default function Chatbot({ language = "en", resetKey }) {
  const [messages, setMessages] = useState([]);
  const [question, setQuestion] = useState("");

  // Clear chat when language changes OR new summary is generated
  useEffect(() => {
    setMessages([]);
    setQuestion("");
    stopSpeech();
  }, [language, resetKey]);

  // Send message
  const send = async () => {
    if (!question.trim()) return;

    const userQuestion = question;

    setMessages((prev) => [...prev, { role: "user", text: userQuestion }]);
    setQuestion("");

    try {
      const res = await askChatbot(userQuestion);
      const aiReply = res.data;

      setMessages((prev) => [...prev, { role: "ai", text: aiReply }]);

      // Speak AI reply
      playAIVoice(aiReply, language);
    } catch (error) {
      console.error("Chatbot error:", error);

      setMessages((prev) => [
        ...prev,
        {
          role: "ai",
          text: "Sorry, I could not process your question.",
        },
      ]);
    }
  };

  // Mic input fills textbox only
  const handleMic = () => {
    startListening(setQuestion);
  };

  // Send on Enter key
  const handleKeyDown = (e) => {
    if (e.key === "Enter") {
      send();
    }
  };

  return (
    <div className="flex flex-col h-full">
      {/* Messages */}
      <div className="flex-1 overflow-y-auto p-4 space-y-3">
        {messages.length === 0 ? (
          <div className="text-slate-400 text-sm text-center mt-10">
            Ask questions about the generated discharge summary.
          </div>
        ) : (
          messages.map((m, i) => (
            <div
              key={i}
              className={`p-3 rounded-lg max-w-[85%] ${
                m.role === "user"
                  ? "bg-indigo-100 text-indigo-800 ml-auto"
                  : "bg-slate-100 text-slate-700 mr-auto"
              }`}
            >
              {m.text}
            </div>
          ))
        )}
      </div>

      {/* Input */}
      <div className="flex gap-2 p-3 border-t">
        <input
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          onKeyDown={handleKeyDown}
          placeholder="Ask something..."
          className="flex-1 px-3 py-2 border rounded-lg"
        />

        {/* Mic */}
        <button
          onClick={handleMic}
          className="px-3 py-2 bg-indigo-50 text-indigo-700 rounded-lg"
        >
          🎤
        </button>

        {/* Send */}
        <button
          onClick={send}
          className="px-4 py-2 bg-indigo-600 text-white rounded-lg"
        >
          Send
        </button>
      </div>
    </div>
  );
}