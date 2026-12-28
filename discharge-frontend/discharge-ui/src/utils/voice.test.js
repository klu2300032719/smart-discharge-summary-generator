import { getVoiceLang } from "./voice";

const CASES = [
  ["en", "english", "en-IN"],
  ["te", "telugu", "te-IN"],
  ["hi", "hindi", "hi-IN"],
  ["ta", "tamil", "ta-IN"],
  ["kn", "kannada", "kn-IN"],
  ["ml", "malayalam", "ml-IN"],
  ["pa", "punjabi", "pa-IN"],
  ["ur", "urdu", "ur-IN"],
];

test.each(CASES)("getVoiceLang maps %s / %s / locale to %s", (code, name, locale) => {
  expect(getVoiceLang(code)).toBe(locale); // value sent by the UI dropdown
  expect(getVoiceLang(name)).toBe(locale);
  expect(getVoiceLang(name.toUpperCase())).toBe(locale);
  expect(getVoiceLang(locale)).toBe(locale);
});

test("getVoiceLang falls back to en-IN", () => {
  expect(getVoiceLang(undefined)).toBe("en-IN");
  expect(getVoiceLang("xx")).toBe("en-IN");
});
