#!/usr/bin/env python3
"""Compare final-character retention under different trailing-silence durations.

Linux CPU diagnostic only. Uses the same Mandarin reference clip for Paraformer,
VoxNexus streaming transducer, and SenseVoice offline decoding.
"""
from __future__ import annotations
import argparse, re, time
from pathlib import Path
import numpy as np
import soundfile as sf
import sherpa_onnx

SR=16000
REF="开放时间早上9点至下午5点"
PADS=[0,100,200,400,700,1000,1500,2000]

def norm(s):
    return re.sub(r"[^\w]", "", s, flags=re.UNICODE).replace("_","").replace("。","")

def edit(a,b):
    p=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        q=[i]
        for j,y in enumerate(b,1):
            q.append(min(q[-1]+1,p[j]+1,p[j-1]+(x!=y)))
        p=q
    return p[-1]

def score(text):
    a,b=list(norm(REF)),list(norm(text))
    return edit(a,b)/max(1,len(a))

def decode_online(kind, paths, audio, pad_ms):
    if kind=="Paraformer":
        rec=sherpa_onnx.OnlineRecognizer.from_paraformer(
            tokens=str(paths["tokens"]),encoder=str(paths["encoder"]),decoder=str(paths["decoder"]),
            num_threads=4,sample_rate=SR,feature_dim=80,enable_endpoint_detection=True,
            rule1_min_trailing_silence=1.8,rule2_min_trailing_silence=0.7,
            rule3_min_utterance_length=20.0,provider="cpu")
    else:
        rec=sherpa_onnx.OnlineRecognizer.from_transducer(
            tokens=str(paths["tokens"]),encoder=str(paths["encoder"]),decoder=str(paths["decoder"]),
            joiner=str(paths["joiner"]),sample_rate=SR,feature_dim=80,num_threads=2,
            decoding_method="modified_beam_search",max_active_paths=4,blank_penalty=0.6,
            model_type="zipformer2",provider="cpu")
    st=rec.create_stream()
    chunks=[]
    step=1600
    for pos in range(0,len(audio),step): chunks.append(audio[pos:pos+step])
    silence=np.zeros(int(SR*pad_ms/1000),dtype=np.float32)
    for pos in range(0,len(silence),step): chunks.append(silence[pos:pos+step])
    captured=[]
    for chunk in chunks:
        st.accept_waveform(SR,chunk)
        while rec.is_ready(st): rec.decode_stream(st)
        if kind=="Paraformer" and rec.is_endpoint(st):
            t=rec.get_result(st).strip()
            if t: captured.append(t)
            rec.reset(st)
    st.input_finished()
    while rec.is_ready(st): rec.decode_stream(st)
    tail=rec.get_result(st).strip()
    if tail: captured.append(tail)
    return "".join(captured)

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--wav",type=Path,required=True)
    p.add_argument("--para-dir",type=Path,required=True)
    p.add_argument("--vx-dir",type=Path,required=True)
    p.add_argument("--sense-model",type=Path,required=True)
    p.add_argument("--sense-tokens",type=Path,required=True)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    audio,sr=sf.read(str(a.wav),dtype="float32",always_2d=True)
    if sr!=SR: raise ValueError(f"Expected {SR} Hz, got {sr}")
    audio=audio.mean(axis=1)
    models={
      "Paraformer": {"tokens":a.para_dir/"tokens.txt","encoder":a.para_dir/"encoder.int8.onnx","decoder":a.para_dir/"decoder.int8.onnx"},
      "VoxNexus": {"tokens":a.vx_dir/"tokens.txt","encoder":a.vx_dir/"encoder.onnx","decoder":a.vx_dir/"decoder.onnx","joiner":a.vx_dir/"joiner.onnx"}
    }
    rows=[]
    # SenseVoice is offline: compare the full utterance with each tail pad.
    sense=sherpa_onnx.OfflineRecognizer.from_sense_voice(model=str(a.sense_model),tokens=str(a.sense_tokens),
        num_threads=2,sample_rate=SR,language="auto",use_itn=True,debug=False)
    for pad in PADS:
        z=np.zeros(int(SR*pad/1000),dtype=np.float32)
        st=sense.create_stream(); st.accept_waveform(SR,np.concatenate([audio,z])); sense.decode_stream(st)
        txt=st.result.text.strip()
        rows.append(("SenseVoice",pad,txt,score(txt)))
        for name,paths in models.items():
            txt=decode_online(name,paths,audio,pad)
            rows.append((name,pad,txt,score(txt)))
    lines=["# Final-character retention test","",
      "- Linux x86_64 CPU / sherpa-onnx 1.13.8; not an Android device test.",
      "- Same Mandarin reference audio; trailing silence varied from 0 to 2000 ms.",
      "- Paraformer uses Trime's current endpoint settings. VoxNexus uses the streaming transducer export; SenseVoice is offline.",
      "- CER is calculated against the published reference. This is one utterance, so it diagnoses endpoint sensitivity, not general accuracy.","",
      "| Model | Tail silence | CER | Final text | Last character correct |",
      "|---|---:|---:|---|:---:|"]
    for name,pad,txt,err in rows:
        ok=norm(txt).endswith(norm(REF)[-1:])
        lines.append(f"| {name} | {pad} ms | {err:.3f} | {txt} | {'yes' if ok else 'NO'} |")
    lines += ["","## Interpretation","",
      "A model that only recovers the final character after longer silence is sensitive to end-of-utterance flushing/endpoint timing. A persistent error even at 2000 ms points more toward acoustic/model decoding than a short-tail cutoff. Compare Android separately before changing Trime."]
    a.output.parent.mkdir(parents=True,exist_ok=True)
    a.output.write_text("\n".join(lines),encoding="utf-8")
    print("\n".join(lines))
if __name__=="__main__": main()
