"""
IndicTrans2 CPU feasibility benchmark (evaluation only - NOT used by the app).

Measures, on THIS machine: model load time, peak RAM, and per-sentence latency
for English <-> {Telugu, Hindi, Tamil, Kannada, Malayalam, Punjabi, Urdu}.

Run inside WSL2/Linux (IndicTransToolkit is not supported on native Windows).
Requires a Hugging Face account that has accepted the model terms (models are gated):
    export HF_TOKEN=...        # or: huggingface-cli login

Uses ONLY synthetic, non-patient sentences.
"""
import json
import os
import resource
import sys
import time

import torch
from IndicTransToolkit.processor import IndicProcessor
from transformers import AutoModelForSeq2SeqLM, AutoTokenizer

EN_INDIC = "ai4bharat/indictrans2-en-indic-dist-200M"
INDIC_EN = "ai4bharat/indictrans2-indic-en-dist-200M"

LANGS = {
    "telugu": "tel_Telu", "hindi": "hin_Deva", "tamil": "tam_Taml", "kannada": "kan_Knda",
    "malayalam": "mal_Mlym", "punjabi": "pan_Guru", "urdu": "urd_Arab",
}

# Synthetic instruction-style sentences (no real patient data, no real prescriptions).
SENTENCES = [
    "Take one tablet of the medicine twice a day after food for five days.",
    "Do not take this medicine on an empty stomach.",
    "Come back for a follow-up visit after seven days.",
    "Avoid driving if you feel drowsy.",
    "Drink plenty of water and rest.",
]


def peak_rss_mb():
    return resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024  # Linux: KB -> MB


def load(ckpt):
    t0 = time.time()
    tok = AutoTokenizer.from_pretrained(ckpt, trust_remote_code=True)
    model = AutoModelForSeq2SeqLM.from_pretrained(ckpt, trust_remote_code=True, torch_dtype=torch.float32)
    model.eval()
    return tok, model, time.time() - t0


def translate(tok, model, ip, sents, src, tgt, beams):
    batch = ip.preprocess_batch(sents, src_lang=src, tgt_lang=tgt)
    inputs = tok(batch, truncation=True, padding="longest", return_tensors="pt", return_attention_mask=True)
    with torch.inference_mode():
        out = model.generate(**inputs, use_cache=True, min_length=0, max_length=256,
                             num_beams=beams, num_return_sequences=1)
    dec = tok.batch_decode(out, skip_special_tokens=True, clean_up_tokenization_spaces=True)
    return ip.postprocess_batch(dec, lang=tgt)


def main():
    beams = int(os.environ.get("BEAMS", "5"))
    torch.set_num_threads(int(os.environ.get("THREADS", os.cpu_count() or 4)))
    ip = IndicProcessor(inference=True)
    report = {"torch": torch.__version__, "threads": torch.get_num_threads(), "beams": beams, "results": []}

    tok, model, load_s = load(EN_INDIC)
    report["en_indic_load_s"] = round(load_s, 1)
    report["rss_after_en_indic_mb"] = round(peak_rss_mb())
    translate(tok, model, ip, SENTENCES[:1], "eng_Latn", "hin_Deva", beams)  # warm-up
    en_indic_outputs = {}
    for name, code in LANGS.items():
        t0 = time.time()
        res = translate(tok, model, ip, SENTENCES, "eng_Latn", code, beams)
        dt = time.time() - t0
        en_indic_outputs[name] = res
        report["results"].append({"dir": f"en->{name}", "sec_per_sentence": round(dt / len(SENTENCES), 2), "sample": res[0]})
    del model

    tok, model, load_s = load(INDIC_EN)
    report["indic_en_load_s"] = round(load_s, 1)
    report["rss_peak_mb"] = round(peak_rss_mb())
    for name, code in LANGS.items():
        t0 = time.time()
        back = translate(tok, model, ip, en_indic_outputs[name], code, "eng_Latn", beams)
        dt = time.time() - t0
        report["results"].append({"dir": f"{name}->en (back-translation)", "sec_per_sentence": round(dt / len(SENTENCES), 2),
                                  "sample_back": back[0]})

    json.dump(report, sys.stdout, ensure_ascii=False, indent=2)
    print()


if __name__ == "__main__":
    main()
