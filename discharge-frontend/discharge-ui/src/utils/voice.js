// utils/voice.js
import { API_BASE } from "../config";

// 🔥 Global audio reference
let currentAudio = null;

/**
 * Clean summary text before voice
 * Removes **, markdown symbols, extra spaces
 */
const cleanTextForVoice = (text) => {
  if (!text) return "";

  return text
    .replace(/\*\*/g, "")
    .replace(/\*/g, "")
    .replace(/#/g, "")
    .replace(/_/g, "")
    .replace(/`/g, "")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
};

/**
 * Browser Text-to-Speech (Fallback)
 */
export const speakText = (text, lang) => {
  stopSpeech(); // stop anything already playing

  const cleanedText = cleanTextForVoice(text);

  const utterance = new SpeechSynthesisUtterance(cleanedText);
  utterance.lang = lang || "en-IN";
  utterance.rate = 0.95;
  utterance.pitch = 1;

  window.speechSynthesis.speak(utterance);
};

/**
 * 🔴 STOP EVERYTHING (AI + Browser)
 */
export const stopSpeech = () => {
  console.log("STOP CLICKED");

  // stop browser speech
  if (window.speechSynthesis) {
    window.speechSynthesis.cancel();
  }

  // stop AI audio
  if (currentAudio) {
    try {
      currentAudio.pause();
      currentAudio.currentTime = 0;
      currentAudio.src = "";
      currentAudio.load();
    } catch (e) {
      console.log("Stop error:", e);
    }
    currentAudio = null;
  }
};

/**
 * Map UI language → API language code
 */
export const getVoiceLang = (lang) => {
  const mapping = {
    english: "en-IN",
    hindi: "hi-IN",
    telugu: "te-IN",
    tamil: "ta-IN",
    kannada: "kn-IN",
    malayalam: "ml-IN",
    marathi: "mr-IN",
    bengali: "bn-IN",
    gujarati: "gu-IN",
    punjabi: "pa-IN",
    urdu: "ur-IN",
  };

  // Accept names ("telugu"), short codes ("te", as sent by the UI dropdown)
  // or locales ("te-IN").
  const key = (lang || "").toLowerCase().replace("_", "-");
  if (mapping[key]) return mapping[key];
  const byCode = {
    en: "en-IN", hi: "hi-IN", te: "te-IN", ta: "ta-IN", kn: "kn-IN",
    ml: "ml-IN", mr: "mr-IN", bn: "bn-IN", gu: "gu-IN", pa: "pa-IN", ur: "ur-IN",
  };
  return byCode[key.split("-")[0]] || "en-IN";
};

/**
 * 🤖 AI Voice (Backend: /api/speak)
 */
export const playAIVoice = async (text, lang) => {
  try {
    stopSpeech(); // always stop previous audio first

    const voiceLang = getVoiceLang(lang);

    // Clean text
    let cleanedText = cleanTextForVoice(text);

    // Important: avoid very long URL request
    // Backend also limits, but frontend limit avoids request failure
    if (cleanedText.length > 450) {
      cleanedText = cleanedText.substring(0, 450);
    }

    const response = await fetch(
      `${API_BASE}/api/speak?text=${encodeURIComponent(cleanedText)}&lang=${encodeURIComponent(voiceLang)}`
    );

    if (!response.ok) {
      throw new Error("AI Voice backend failed");
    }

    const blob = await response.blob();

    if (!blob || blob.size === 0) {
      throw new Error("Empty audio response");
    }

    const url = window.URL.createObjectURL(blob);

    const audio = new Audio(url);

    // store globally so Stop can access it
    currentAudio = audio;

    // cleanup after finish
    audio.onended = () => {
      window.URL.revokeObjectURL(url);
      currentAudio = null;
    };

    audio.onerror = () => {
      window.URL.revokeObjectURL(url);
      currentAudio = null;
    };

    await audio.play();

  } catch (error) {
    console.error("AI Voice Error:", error);

    stopSpeech(); // cleanup

    alert("AI Voice failed. Using browser voice instead.");
    speakText(text, getVoiceLang(lang));
  }
};

/**
 * 🎤 Speech-to-Text (Mic)
 */
export const startListening = (setText) => {
  const SpeechRecognition =
    window.SpeechRecognition || window.webkitSpeechRecognition;

  if (!SpeechRecognition) {
    alert("Speech recognition not supported");
    return;
  }

  const recognition = new SpeechRecognition();
  recognition.lang = "en-IN";

  recognition.onresult = (event) => {
    setText(event.results[0][0].transcript);
  };

  recognition.onerror = (event) => {
    console.error("Speech recognition error:", event.error);
  };

  recognition.start();
};