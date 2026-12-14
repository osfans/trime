#!/usr/bin/env python3
"""Evaluate candidate streaming ASR models on public Chinese and code-switch corpora.

This is a CPU screening benchmark, not an Android performance test. It loads a
deterministic shuffled sample from AISHELL-1 and the held-out ASCEND test split,
then compares Trime's Paraformer baseline against small streaming candidates.
"""
from __future__ import annotations

import argparse
import gc
import io
import statistics
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

import numpy as np
import soundfile as sf
from datasets import Audio, load_dataset
import sherpa_onnx

SAMPLE_RATE = 16000
NUMERAL_MAP = str.maketrans({
    "零": "0", "〇": "0", "一": "1", "二": "2", "两": "2",
    "三": "3", "四": "4", "五": "5", "六": "6", "七": "7",
    "八": "8", "九": "9",
})
NUMBER_WORDS = {
    "zero": "0", "one": "1", "two": "2", "three": "3", "four": "4",
    "five": "5", "six": "6", "seven": "7", "eight": "8", "nine": "9",
    "ten": "10", "eleven": "11", "twelve": "12", "thirteen": "13",
    "fourteen": "14", "fifteen": "15", "sixteen": "16", "seventeen": "17",
    "eighteen": "18", "nineteen": "19", "twenty": "20", "fifty": "50",
}


@dataclass
class Sample:
    corpus: str
    language: str
    reference: str
    audio: np.ndarray
    duration: float
    sample_id: str


def edit_distance(a: list[str], b: list[str]) -> int:
    previous = list(range(len(b) + 1))
    for i, left in enumerate(a, 1):
        current = [i]
        for j, right in enumerate(b, 1):
            current.append(min(
                current[-1] + 1,
                previous[j] + 1,
                previous[j - 1] + (left != right),
            ))
        previous = current
    return previous[-1]


def normalize_chars(text: str) -> list[str]:
    text = text.lower().translate(NUMERAL_MAP)
    return [c for c in text if c.isalnum()]


def normalize_words(text: str) -> list[str]:
    import re
    words = re.findall(r"[a-z]+|\\d+", text.lower())
    return [NUMBER_WORDS.get(w, w) for w in words]


def resample(audio: np.ndarray, source_rate: int) -> np.ndarray:
    if source_rate == SAMPLE_RATE:
        return audio.astype(np.float32, copy=False)
    if source_rate <= 0:
        raise ValueError(f"Invalid source sample rate: {source_rate}")
    target_len = max(1, round(len(audio) * SAMPLE_RATE / source_rate))
    old_x = np.arange(len(audio), dtype=np.float64)
    new_x = np.linspace(0, max(0, len(audio) - 1), target_len)
    return np.interp(new_x, old_x, audio).astype(np.float32)


def decode_audio_field(field: dict) -> tuple[np.ndarray, int]:
    raw = field.get("bytes")
    path = field.get("path")
    if raw:
        audio, sr = sf.read(io.BytesIO(raw), dtype="float32", always_2d=True)
    elif path:
        audio, sr = sf.read(path, dtype="float32", always_2d=True)
    else:
        raise ValueError("HF dataset audio field has neither bytes nor path")
    mono = audio.mean(axis=1)
    return resample(mono, int(sr)), SAMPLE_RATE


def sample_dataset(path: str, config: str | None, split: str, corpus: str,
                   max_items: int, seed: int, language: str | None = None) -> list[Sample]:
    ds = load_dataset(path, name=config, split=split, streaming=True)
    ds = ds.cast_column("audio", Audio(decode=False))
    ds = ds.shuffle(seed=seed, buffer_size=2000)
    if language:
        ds = ds.filter(lambda row: row.get("language") == language)

    output: list[Sample] = []
    for row in ds:
        reference = str(row.get("text") or row.get("transcription") or "").strip()
        if not reference or reference == "[UNK]":
            continue
        try:
            audio, sr = decode_audio_field(row["audio"])
        except Exception as exc:
            print(f"skip unreadable audio {row.get('id') or row.get('name')}: {exc}")
            continue
        duration = len(audio) / sr
        if duration < 1.2 or duration > 15.0:
            continue
        sample_id = str(row.get("id") or row.get("name") or len(output))
        output.append(Sample(corpus, language or str(row.get("language") or "zh"),
                             reference, audio, duration, sample_id))
        if len(output) >= max_items:
            break
    if len(output) < max_items:
        print(f"WARNING: {corpus}/{language or 'all'} loaded only {len(output)} of {max_items} requested clips")
    return output


def transcribe_online(recognizer, audio: np.ndarray, tail_seconds: float) -> str:
    stream = recognizer.create_stream()
    stream.accept_waveform(SAMPLE_RATE, audio)
    if tail_seconds > 0:
        stream.accept_waveform(
            SAMPLE_RATE,
            np.zeros(int(tail_seconds * SAMPLE_RATE), dtype=np.float32),
        )
    stream.input_finished()
    while recognizer.is_ready(stream):
        recognizer.decode_stream(stream)
    return recognizer.get_result(stream).strip()


def transcribe_sensevoice(recognizer, audio: np.ndarray) -> str:
    stream = recognizer.create_stream()
    stream.accept_waveform(SAMPLE_RATE, audio)
    recognizer.decode_stream(stream)
    return stream.result.text.strip()


def metric_for(sample: Sample, hypothesis: str) -> tuple[str, int, int]:
    if sample.language == "en":
        ref = normalize_words(sample.reference)
        hyp = normalize_words(hypothesis)
        return "WER", edit_distance(ref, hyp), max(1, len(ref))
    ref = normalize_chars(sample.reference)
    hyp = normalize_chars(hypothesis)
    return "CER", edit_distance(ref, hyp), max(1, len(ref))


def build_engines(args):
    engines: list[tuple[str, Callable[[], object], Callable[[object, np.ndarray], str], set[str]]] = []

    def build_para():
        return sherpa_onnx.OnlineRecognizer.from_paraformer(
            tokens=str(args.para_tokens),
            encoder=str(args.para_encoder),
            decoder=str(args.para_decoder),
            num_threads=4,
            sample_rate=SAMPLE_RATE,
            feature_dim=80,
            enable_endpoint_detection=False,
            provider="cpu",
        )

    engines.append((
        "Current Paraformer INT8 (4T)", build_para,
        lambda r, a: transcribe_online(r, a, 0.5), {"AISHELL-1", "ASCEND-mixed", "ASCEND-en"},
    ))

    def build_pkufool():
        return sherpa_onnx.OnlineRecognizer.from_transducer(
            tokens=str(args.pkufool_tokens),
            encoder=str(args.pkufool_encoder),
            decoder=str(args.pkufool_decoder),
            joiner=str(args.pkufool_joiner),
            num_threads=2,
            sample_rate=SAMPLE_RATE,
            feature_dim=80,
            decoding_method="greedy_search",
            model_type="zipformer2",
            modeling_unit="bpe",
            bpe_vocab=str(args.pkufool_vocab),
            provider="cpu",
        )

    engines.append((
        "PKUFool Zipformer Small Transducer FP16 (2T)", build_pkufool,
        lambda r, a: transcribe_online(r, a, 1.5), {"AISHELL-1", "ASCEND-mixed", "ASCEND-en"},
    ))

    def build_official():
        return sherpa_onnx.OnlineRecognizer.from_transducer(
            tokens=str(args.small_bilingual_dir / "tokens.txt"),
            encoder=str(args.small_bilingual_dir / "encoder-epoch-99-avg-1.int8.onnx"),
            decoder=str(args.small_bilingual_dir / "decoder-epoch-99-avg-1.onnx"),
            joiner=str(args.small_bilingual_dir / "joiner-epoch-99-avg-1.int8.onnx"),
            num_threads=2,
            sample_rate=SAMPLE_RATE,
            feature_dim=80,
            decoding_method="greedy_search",
            provider="cpu",
        )

    engines.append((
        "Sherpa small bilingual Zipformer INT8 (2T)", build_official,
        lambda r, a: transcribe_online(r, a, 1.5), {"AISHELL-1", "ASCEND-mixed", "ASCEND-en"},
    ))

    def build_chinese_ctc():
        return sherpa_onnx.OnlineRecognizer.from_zipformer2_ctc(
            tokens=str(args.zipformer_tokens),
            model=str(args.zipformer_model),
            num_threads=2,
            sample_rate=SAMPLE_RATE,
            feature_dim=80,
            enable_endpoint_detection=False,
            decoding_method="greedy_search",
            provider="cpu",
        )

    engines.append((
        "Chinese Zipformer Small CTC INT8 (2T)", build_chinese_ctc,
        lambda r, a: transcribe_online(r, a, 1.5), {"AISHELL-1"},
    ))

    def build_sense():
        return sherpa_onnx.OfflineRecognizer.from_sense_voice(
            model=str(args.sense_model),
            tokens=str(args.sense_tokens),
            num_threads=2,
            sample_rate=SAMPLE_RATE,
            language="auto",
            use_itn=True,
            debug=False,
        )

    engines.append((
        "SenseVoiceSmall INT8 + ITN (2T)", build_sense,
        transcribe_sensevoice, {"AISHELL-1", "ASCEND-mixed", "ASCEND-en"},
    ))

    # Gated VoxNexus INT8 exports are optional. Chinese and English are
    # separate models; the zh model is also tested on the code-switch split.
    if args.voxnexus_zh_dir and all((args.voxnexus_zh_dir / name).is_file() for name in ("tokens.txt", "encoder.onnx", "decoder.onnx", "joiner.onnx")):
        zh_dir = args.voxnexus_zh_dir

        def build_voxnexus_zh():
            return sherpa_onnx.OnlineRecognizer.from_transducer(
                tokens=str(zh_dir / "tokens.txt"),
                encoder=str(zh_dir / "encoder.onnx"),
                decoder=str(zh_dir / "decoder.onnx"),
                joiner=str(zh_dir / "joiner.onnx"),
                num_threads=2,
                sample_rate=SAMPLE_RATE,
                feature_dim=80,
                decoding_method="modified_beam_search",
                max_active_paths=4,
                blank_penalty=0.6,
                model_type="zipformer2",
                provider="cpu",
            )

        engines.append((
            "VoxNexus zh-28M INT8 (2T)", build_voxnexus_zh,
            lambda r, a: transcribe_online(r, a, 1.5),
            {"AISHELL-1", "ASCEND-mixed"},
        ))

    if args.voxnexus_en_dir and all((args.voxnexus_en_dir / name).is_file() for name in ("tokens.txt", "encoder.onnx", "decoder.onnx", "joiner.onnx")):
        en_dir = args.voxnexus_en_dir

        def build_voxnexus_en():
            return sherpa_onnx.OnlineRecognizer.from_transducer(
                tokens=str(en_dir / "tokens.txt"),
                encoder=str(en_dir / "encoder.onnx"),
                decoder=str(en_dir / "decoder.onnx"),
                joiner=str(en_dir / "joiner.onnx"),
                num_threads=2,
                sample_rate=SAMPLE_RATE,
                feature_dim=80,
                decoding_method="modified_beam_search",
                max_active_paths=4,
                blank_penalty=0.0,
                model_type="zipformer2",
                provider="cpu",
            )

        engines.append((
            "VoxNexus en-24M INT8 (2T)", build_voxnexus_en,
            lambda r, a: transcribe_online(r, a, 1.5),
            {"ASCEND-en"},
        ))
    return engines


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--para-encoder", type=Path, required=True)
    p.add_argument("--para-decoder", type=Path, required=True)
    p.add_argument("--para-tokens", type=Path, required=True)
    p.add_argument("--pkufool-encoder", type=Path, required=True)
    p.add_argument("--pkufool-decoder", type=Path, required=True)
    p.add_argument("--pkufool-joiner", type=Path, required=True)
    p.add_argument("--pkufool-tokens", type=Path, required=True)
    p.add_argument("--pkufool-vocab", type=Path, required=True)
    p.add_argument("--small-bilingual-dir", type=Path, required=True)
    p.add_argument("--zipformer-model", type=Path, required=True)
    p.add_argument("--zipformer-tokens", type=Path, required=True)
    p.add_argument("--sense-model", type=Path, required=True)
    p.add_argument("--sense-tokens", type=Path, required=True)
    p.add_argument("--voxnexus-zh-dir", type=Path, default=None)
    p.add_argument("--voxnexus-en-dir", type=Path, default=None)
    p.add_argument("--aishell-count", type=int, default=120)
    p.add_argument("--ascend-mixed-count", type=int, default=100)
    p.add_argument("--ascend-en-count", type=int, default=60)
    p.add_argument("--output", type=Path, required=True)
    args = p.parse_args()

    print("Loading deterministic, held-out public corpus samples...")
    corpora = {
        "AISHELL-1": sample_dataset(
            "OmniEvalKit/omnievalkit-dataset", "aishell1_test", "test",
            "AISHELL-1", args.aishell_count, seed=20261214,
        ),
        "ASCEND-mixed": sample_dataset(
            "CAiRE/ASCEND", None, "test", "ASCEND-mixed",
            args.ascend_mixed_count, seed=20261214, language="mixed",
        ),
        "ASCEND-en": sample_dataset(
            "CAiRE/ASCEND", None, "test", "ASCEND-en",
            args.ascend_en_count, seed=20261215, language="en",
        ),
    }
    all_samples = [sample for group in corpora.values() for sample in group]
    if not all_samples:
        raise RuntimeError("No public test samples were loaded")

    models = build_engines(args)
    report = [
        "# Public corpus ASR benchmark",
        "",
        "- Runtime: sherpa-onnx Python 1.13.8.",
        "- Platform: GitHub Actions Linux x86_64 CPU; not Android.",
        "- Corpora: AISHELL-1 held-out test split; ASCEND held-out test split (mixed-language and English utterances).",
        "- Samples are deterministically shuffled with fixed seeds; audio shorter than 1.2 s or longer than 15 s is skipped.",
        "- AISHELL-1 and ASCEND clips are decoded as 16 kHz mono; non-16 kHz samples are resampled to 16 kHz.",
        "- Chinese CER and code-switch CER remove whitespace/punctuation and normalize basic Chinese number glyphs. English WER lowercases, strips punctuation and normalizes common number words.",
        "- Streaming models receive complete utterances plus tail silence for throughput/accuracy screening. Timings below are model inference wall-time, not real-time first-partial latency.",
        "- These CPU results do not establish Android performance.",
        "- VoxNexus is tested as two distinct engines: zh-28M on AISHELL-1 and ASCEND-mixed; en-24M on ASCEND-en. If its gated model files are unavailable, those rows are omitted.",
        "",
        "| Corpus | Loaded clips | Audio hours |",
        "|---|---:|---:|",
    ]
    for name, samples in corpora.items():
        report.append(f"| {name} | {len(samples)} | {sum(s.duration for s in samples) / 3600:.3f} |")
    report += ["", "## Aggregate accuracy and speed", ""]

    for engine_name, factory, transcribe, supported in models:
        init_start = time.perf_counter()
        recognizer = factory()
        init_seconds = time.perf_counter() - init_start
        stats: dict[str, dict] = {}
        latencies: list[float] = []
        for corpus_name, samples in corpora.items():
            if corpus_name not in supported or not samples:
                continue
            total_errors = 0
            total_ref = 0
            total_audio = 0.0
            total_decode = 0.0
            error_metric = "WER" if corpus_name == "ASCEND-en" else "CER"
            failed = 0
            for sample in samples:
                t0 = time.perf_counter()
                hypothesis = transcribe(recognizer, sample.audio)
                elapsed = time.perf_counter() - t0
                latencies.append(elapsed)
                total_decode += elapsed
                total_audio += sample.duration
                metric, errors, ref_len = metric_for(sample, hypothesis)
                if metric != error_metric:
                    raise RuntimeError(f"Metric mismatch for {sample.sample_id}: {metric} vs {error_metric}")
                total_errors += errors
                total_ref += ref_len
            stats[corpus_name] = {
                "metric": error_metric,
                "rate": total_errors / max(1, total_ref),
                "count": len(samples),
                "audio": total_audio,
                "decode": total_decode,
                "rtf": total_decode / max(1e-6, total_audio),
            }

        report.append(f"### {engine_name}")
        report.append("")
        report.append(f"- Model initialization: {init_seconds:.3f} s")
        report.append("")
        report.append("| Corpus | Metric | Error rate | Clips | Audio minutes | Decode minutes | RTF |")
        report.append("|---|---|---:|---:|---:|---:|---:|")
        for corpus_name, stat in stats.items():
            report.append(
                f"| {corpus_name} | {stat['metric']} | {stat['rate']:.3%} | {stat['count']} | "
                f"{stat['audio']/60:.2f} | {stat['decode']/60:.2f} | {stat['rtf']:.3f} |"
            )
        if latencies:
            report.append("")
            report.append(
                f"- Per-utterance inference p50/p90: "
                f"{statistics.median(latencies):.3f} / "
                f"{float(np.percentile(latencies, 90)):.3f} s"
            )
        report.append("")
        del recognizer
        gc.collect()

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text("\n".join(report), encoding="utf-8")
    print("\n".join(report))


if __name__ == "__main__":
    main()
