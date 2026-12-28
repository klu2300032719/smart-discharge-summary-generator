import axios from "axios";

import { API_BASE as BASE } from "../config";

export const generateSummary = (formData) =>
  axios.post(`${BASE}/generate`, formData);

export const downloadPdf = (name) =>
  axios.get(`${BASE}/download/${name}`, { responseType: "blob" });

// ⭐ Chatbot API
export const askChatbot = (question) =>
  axios.post(`${BASE}/chat`, { question });