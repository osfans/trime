#!/usr/bin/env python3
"""Real-time paced file simulation: VAD + offline SenseVoice vs streaming Paraformer."""
from __future__ import annotations

import argparse
import json
import queue
import re
import threading
import time
from pathlib import Path

import numpy as np
import soundfile as sf
import sherpa_onnx

SAMPLE_RATE = 16000
CHUNK_SAMPLES = SAMPLE_RATE // 10
REFERENCES = {
    "zh.wav": ("CER", "开放时间早上9点至下午5点。"),
    "en.wav": ("WER", "The tribal chieftain called for the boy and presented him with 50 pieces of gold."),
}


def edit_distance(a, b):
    prev = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i]
        for j, y in enumerate(b, 1):
            cur.append(min(cur[-1] + 1, prev[j] + 1, prev[j - 1] + (x != y)))
        prev = cur
    return prev[-1]


def error_rate(name, text):
    metric, ref = REFERENCES[name]
    if metric == "CER":
        digit_map = str.maketrans({
            "零": "0", "〇": "0", "一": "1", "二": "2", "两": "2",
            "三": "3", "四": "4", "五": "5", "六": "6", "七": "7",
            "八": "8", "九": "9",
        })
        norm = lambda s: list(re.sub(r"[^\w]", "", s.translate(digit_map), flags=re.UNICODE).replace("_", ""))
    else:
        number_words = {
            "zero": "0", "one": "1", "two": "2", "three": "3", "four": "4",
            "five": "5", "six": "6", "seven": "7", "eight": "8", "nine": "9",
            "ten": "10", "eleven": "11", "twelve": "12", "thirteen": "13",
            "fourteen": "14", "fifteen": "15", "sixteen": "16", "seventeen": "17",
            "eighteen": "18", "nineteen": "19", "twenty": "20", "fifty": "50",
        }
        norm = lambda s: [number_words.get(w, w) for w in re.findall(r"[a-z]+|\d+", s.lower())]
    truth, hyp = norm(ref), norm(text)
    return metric, edit_distance(truth, hyp) / max(1, len(truth))


def join_segments(parts):
    result = ""
    for part in parts:
        part = part.strip()
        if not part:
            continue
        if result and result[-1].isascii() and part[0].isascii():
            if (result[-1].isalnum() and part[0].isalnum()) or (result[-1] in ".?!;:" and part[0].isalnum()):
                result += " "
        result += part
    return result


def load_audio(path):
    audio, sr = sf.read(str(path), dtype="float32", always_2d=True)
    if sr != SAMPLE_RATE:
        raise RuntimeError(f"{path}: expected {SAMPLE_RATE} Hz, got {sr}")
    audio = audio.mean(axis=1)
    # Add trailing silence so both VAD and endpoint detection can finish naturally.
    return np.concatenate([audio, np.zeros(int(1.5 * SAMPLE_RATE), dtype=np.float32)])


def paced_queue(audio):
    q = queue.Queue()
    started_at = time.perf_counter()

    def produce():
        for start in range(0, len(audio), CHUNK_SAMPLES):
            deadline = started_at + ((start // CHUNK_SAMPLES) + 1) * 0.1
            delay = deadline - time.perf_counter()
            if delay > 0:
                time.sleep(delay)
            q.put(audio[start : start + CHUNK_SAMPLES])
        q.put(None)

    threading.Thread(target=produce, daemon=True).start()
    return q, started_at


def simulate_sensevoice(model, tokens, vad_model, audio, min_silence):
    recognizer = sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(model), tokens=str(tokens), num_threads=2,
        sample_rate=SAMPLE_RATE, language="auto", use_itn=True, debug=False,
    )
    vad_config = sherpa_onnx.VadModelConfig()
    vad_config.silero_vad.model = str(vad_model)
    vad_config.silero_vad.threshold = 0.5
    vad_config.silero_vad.min_silence_duration = min_silence
    vad_config.silero_vad.min_speech_duration = 0.25
    vad_config.silero_vad.max_speech_duration = 8
    vad_config.sample_rate = SAMPLE_RATE
    vad = sherpa_onnx.VoiceActivityDetector(vad_config, buffer_size_in_seconds=20)
    window_size = vad_config.silero_vad.window_size

    q, started_at = paced_queue(audio)
    buffer = np.array([], dtype=np.float32)
    offset = 0
    speech_started = False
    last_partial_at = 0.0
    first_partial_ms = None
    partial_decodes = 0
    decode_seconds = 0.0
    final_segments = []
    last_final_ms = None

    while True:
        samples = q.get()
        if samples is None:
            break
        buffer = np.concatenate([buffer, samples])
        while offset + window_size <= len(buffer):
            vad.accept_waveform(buffer[offset : offset + window_size])
            offset += window_size

        if not speech_started and vad.is_speech_detected():
            speech_started = True
            last_partial_at = time.perf_counter()

        now = time.perf_counter()
        if speech_started and now - last_partial_at >= 0.2:
            stream = recognizer.create_stream()
            stream.accept_waveform(SAMPLE_RATE, buffer)
            t0 = time.perf_counter()
            recognizer.decode_stream(stream)
            decode_seconds += time.perf_counter() - t0
            partial_decodes += 1
            text = stream.result.text.strip()
            if text and first_partial_ms is None:
                first_partial_ms = (time.perf_counter() - started_at) * 1000
            last_partial_at = time.perf_counter()

        while not vad.empty():
            segment = vad.front
            stream = recognizer.create_stream()
            stream.accept_waveform(SAMPLE_RATE, segment.samples)
            vad.pop()
            t0 = time.perf_counter()
            recognizer.decode_stream(stream)
            decode_seconds += time.perf_counter() - t0
            partial_decodes += 1
            segment_text = stream.result.text.strip()
            if segment_text:
                final_segments.append(segment_text)
                last_final_ms = (time.perf_counter() - started_at) * 1000
            buffer = np.array([], dtype=np.float32)
            offset = 0
            speech_started = False
            last_partial_at = 0.0

    elapsed_ms = (time.perf_counter() - started_at) * 1000
    return {
        "engine": f"SenseVoice INT8 + Silero VAD {min_silence:.2f}s / 2 threads",
        "first_partial_ms": first_partial_ms,
        "final_ms": last_final_ms if last_final_ms is not None else elapsed_ms,
        "decode_calls": partial_decodes,
        "decode_elapsed_seconds": decode_seconds,
        "text": join_segments(final_segments),
    }


def simulate_paraformer(encoder, decoder, tokens, audio):
    recognizer = sherpa_onnx.OnlineRecognizer.from_paraformer(
        tokens=str(tokens), encoder=str(encoder), decoder=str(decoder),
        num_threads=4, sample_rate=SAMPLE_RATE, feature_dim=80,
        enable_endpoint_detection=True,
        rule1_min_trailing_silence=1.8,
        rule2_min_trailing_silence=0.7,
        rule3_min_utterance_length=20.0,
        provider="cpu",
    )
    stream = recognizer.create_stream()
    q, started_at = paced_queue(audio)
    first_partial_ms = None
    final_segments = []
    endpoint_ms = None
    decode_calls = 0
    decode_seconds = 0.0
    while True:
        samples = q.get()
        if samples is None:
            break
        stream.accept_waveform(SAMPLE_RATE, samples)
        while recognizer.is_ready(stream):
            t0 = time.perf_counter()
            recognizer.decode_stream(stream)
            decode_seconds += time.perf_counter() - t0
            decode_calls += 1
        text = recognizer.get_result(stream).strip()
        if text and first_partial_ms is None:
            first_partial_ms = (time.perf_counter() - started_at) * 1000
        if recognizer.is_endpoint(stream):
            if text:
                final_segments.append(text)
                endpoint_ms = (time.perf_counter() - started_at) * 1000
            recognizer.reset(stream)

    elapsed_ms = (time.perf_counter() - started_at) * 1000
    if not final_segments:
        tail_text = recognizer.get_result(stream).strip()
        if tail_text:
            final_segments.append(tail_text)
    return {
        "engine": "Current streaming Paraformer INT8 / 4 threads",
        "first_partial_ms": first_partial_ms,
        "final_ms": endpoint_ms if endpoint_ms is not None else elapsed_ms,
        "decode_calls": decode_calls,
        "decode_elapsed_seconds": decode_seconds,
        "text": join_segments(final_segments),
    }



def simulate_zipformer_ctc(model, tokens, audio):
    recognizer = sherpa_onnx.OnlineRecognizer.from_zipformer2_ctc(
        tokens=str(tokens), model=str(model), num_threads=2,
        sample_rate=SAMPLE_RATE, feature_dim=80,
        enable_endpoint_detection=True,
        rule1_min_trailing_silence=1.8,
        rule2_min_trailing_silence=0.7,
        rule3_min_utterance_length=20.0,
        decoding_method="greedy_search", provider="cpu",
    )
    stream = recognizer.create_stream()
    q, started_at = paced_queue(audio)
    first_partial_ms = None
    final_segments = []
    endpoint_ms = None
    decode_calls = 0
    decode_seconds = 0.0
    while True:
        samples = q.get()
        if samples is None:
            break
        stream.accept_waveform(SAMPLE_RATE, samples)
        while recognizer.is_ready(stream):
            t0 = time.perf_counter()
            recognizer.decode_stream(stream)
            decode_seconds += time.perf_counter() - t0
            decode_calls += 1
        result = recognizer.get_result(stream)
        text = result.text.strip() if hasattr(result, "text") else str(result).strip()
        if text and first_partial_ms is None:
            first_partial_ms = (time.perf_counter() - started_at) * 1000
        if recognizer.is_endpoint(stream):
            if text:
                final_segments.append(text)
                endpoint_ms = (time.perf_counter() - started_at) * 1000
            recognizer.reset(stream)

    elapsed_ms = (time.perf_counter() - started_at) * 1000
    if not final_segments:
        result = recognizer.get_result(stream)
        tail_text = result.text.strip() if hasattr(result, "text") else str(result).strip()
        if tail_text:
            final_segments.append(tail_text)
    return {
        "engine": "Streaming Zipformer Small CTC INT8 / 2 threads",
        "first_partial_ms": first_partial_ms,
        "final_ms": endpoint_ms if endpoint_ms is not None else elapsed_ms,
        "decode_calls": decode_calls,
        "decode_elapsed_seconds": decode_seconds,
        "text": join_segments(final_segments),
    }



def simulate_pkufool_zipformer_ctc(model, tokens, vocab, audio):
    # This model uses a BPE vocabulary. Configure it explicitly instead of
    # relying on the convenience factory's default cjkchar decoding.
    from sherpa_onnx.lib._sherpa_onnx import (
        EndpointConfig,
        FeatureExtractorConfig,
        OnlineCtcFstDecoderConfig,
        OnlineModelConfig,
        OnlineRecognizer as NativeOnlineRecognizer,
        OnlineRecognizerConfig,
        OnlineZipformer2CtcModelConfig,
        ProviderConfig,
    )

    started_init = time.perf_counter()
    model_config = OnlineModelConfig(
        zipformer2_ctc=OnlineZipformer2CtcModelConfig(model=str(model)),
        provider_config=ProviderConfig(provider="cpu"),
        tokens=str(tokens),
        num_threads=2,
        modeling_unit="bpe",
        bpe_vocab=str(vocab),
    )
    config = OnlineRecognizerConfig(
        feat_config=FeatureExtractorConfig(sampling_rate=SAMPLE_RATE, feature_dim=80),
        model_config=model_config,
        endpoint_config=EndpointConfig(
            rule1_min_trailing_silence=1.8,
            rule2_min_trailing_silence=0.7,
            rule3_min_utterance_length=20.0,
        ),
        ctc_fst_decoder_config=OnlineCtcFstDecoderConfig(),
        enable_endpoint=True,
        decoding_method="greedy_search",
    )
    recognizer = NativeOnlineRecognizer(config)
    init_seconds = time.perf_counter() - started_init
    stream = recognizer.create_stream()
    q, started_at = paced_queue(audio)
    first_partial_ms = None
    final_segments = []
    endpoint_ms = None
    decode_calls = 0
    decode_seconds = 0.0

    while True:
        samples = q.get()
        if samples is None:
            break
        stream.accept_waveform(SAMPLE_RATE, samples)
        while recognizer.is_ready(stream):
            t0 = time.perf_counter()
            recognizer.decode_stream(stream)
            decode_seconds += time.perf_counter() - t0
            decode_calls += 1
        text = recognizer.get_result(stream).text.strip()
        if text and first_partial_ms is None:
            first_partial_ms = (time.perf_counter() - started_at) * 1000
        if recognizer.is_endpoint(stream):
            if text:
                final_segments.append(text)
                endpoint_ms = (time.perf_counter() - started_at) * 1000
            recognizer.reset(stream)

    elapsed_ms = (time.perf_counter() - started_at) * 1000
    if not final_segments:
        tail_text = recognizer.get_result(stream).text.strip()
        if tail_text:
            final_segments.append(tail_text)
    return {
        "engine": f"PKUFool Zipformer Small Bilingual CTC INT8 / 2 threads (init {init_seconds:.2f}s)",
        "first_partial_ms": first_partial_ms,
        "final_ms": endpoint_ms if endpoint_ms is not None else elapsed_ms,
        "decode_calls": decode_calls,
        "decode_elapsed_seconds": decode_seconds,
        "text": join_segments(final_segments),
    }



def simulate_pkufool_transducer(encoder, decoder, joiner, tokens, vocab, audio, decoding_method):
    started_init = time.perf_counter()
    recognizer = sherpa_onnx.OnlineRecognizer.from_transducer(
        tokens=str(tokens),
        encoder=str(encoder),
        decoder=str(decoder),
        joiner=str(joiner),
        num_threads=2,
        sample_rate=SAMPLE_RATE,
        feature_dim=80,
        enable_endpoint_detection=True,
        rule1_min_trailing_silence=1.8,
        rule2_min_trailing_silence=0.7,
        rule3_min_utterance_length=20.0,
        decoding_method=decoding_method,
        max_active_paths=4,
        model_type="zipformer2",
        modeling_unit="bpe",
        bpe_vocab=str(vocab),
        provider="cpu",
    )
    init_seconds = time.perf_counter() - started_init

    stream = recognizer.create_stream()
    q, started_at = paced_queue(audio)
    first_partial_ms = None
    final_segments = []
    endpoint_ms = None
    decode_calls = 0
    decode_seconds = 0.0

    while True:
        samples = q.get()
        if samples is None:
            break
        stream.accept_waveform(SAMPLE_RATE, samples)
        while recognizer.is_ready(stream):
            t0 = time.perf_counter()
            recognizer.decode_stream(stream)
            decode_seconds += time.perf_counter() - t0
            decode_calls += 1
        text = recognizer.get_result(stream).strip()
        if text and first_partial_ms is None:
            first_partial_ms = (time.perf_counter() - started_at) * 1000
        if recognizer.is_endpoint(stream):
            if text:
                final_segments.append(text)
                endpoint_ms = (time.perf_counter() - started_at) * 1000
            recognizer.reset(stream)

    stream.input_finished()
    while recognizer.is_ready(stream):
        t0 = time.perf_counter()
        recognizer.decode_stream(stream)
        decode_seconds += time.perf_counter() - t0
        decode_calls += 1

    tail_text = recognizer.get_result(stream).strip()
    if tail_text:
        final_segments.append(tail_text)

    elapsed_ms = (time.perf_counter() - started_at) * 1000
    return {
        "engine": f"PKUFool Zipformer Small Bilingual Transducer FP16 / {decoding_method} / 2 threads (init {init_seconds:.2f}s)",
        "first_partial_ms": first_partial_ms,
        "final_ms": endpoint_ms if endpoint_ms is not None else elapsed_ms,
        "decode_calls": decode_calls,
        "decode_elapsed_seconds": decode_seconds,
        "text": join_segments(final_segments),
    }




def simulate_official_small_bilingual_zipformer(encoder, decoder, joiner, tokens, audio):
    started_init = time.perf_counter()
    recognizer = sherpa_onnx.OnlineRecognizer.from_transducer(
        tokens=str(tokens),
        encoder=str(encoder),
        decoder=str(decoder),
        joiner=str(joiner),
        num_threads=2,
        sample_rate=SAMPLE_RATE,
        feature_dim=80,
        enable_endpoint_detection=True,
        rule1_min_trailing_silence=1.8,
        rule2_min_trailing_silence=0.7,
        rule3_min_utterance_length=20.0,
        decoding_method="greedy_search",
        provider="cpu",
    )
    init_seconds = time.perf_counter() - started_init
    stream = recognizer.create_stream()
    q, started_at = paced_queue(audio)
    first_partial_ms = None
    final_segments = []
    endpoint_ms = None
    decode_calls = 0
    decode_seconds = 0.0

    while True:
        samples = q.get()
        if samples is None:
            break
        stream.accept_waveform(SAMPLE_RATE, samples)
        while recognizer.is_ready(stream):
            t0 = time.perf_counter()
            recognizer.decode_stream(stream)
            decode_seconds += time.perf_counter() - t0
            decode_calls += 1
        text = recognizer.get_result(stream).strip()
        if text and first_partial_ms is None:
            first_partial_ms = (time.perf_counter() - started_at) * 1000
        if recognizer.is_endpoint(stream):
            if text:
                final_segments.append(text)
                endpoint_ms = (time.perf_counter() - started_at) * 1000
            recognizer.reset(stream)

    stream.input_finished()
    while recognizer.is_ready(stream):
        t0 = time.perf_counter()
        recognizer.decode_stream(stream)
        decode_seconds += time.perf_counter() - t0
        decode_calls += 1
    tail_text = recognizer.get_result(stream).strip()
    if tail_text:
        final_segments.append(tail_text)

    elapsed_ms = (time.perf_counter() - started_at) * 1000
    return {
        "engine": f"Sherpa Small Bilingual Zipformer INT8 / 2 threads (init {init_seconds:.2f}s)",
        "first_partial_ms": first_partial_ms,
        "final_ms": endpoint_ms if endpoint_ms is not None else elapsed_ms,
        "decode_calls": decode_calls,
        "decode_elapsed_seconds": decode_seconds,
        "text": join_segments(final_segments),
    }



def main():
    p = argparse.ArgumentParser()
    p.add_argument("--sense-model", type=Path, required=True)
    p.add_argument("--sense-tokens", type=Path, required=True)
    p.add_argument("--para-encoder", type=Path, required=True)
    p.add_argument("--para-decoder", type=Path, required=True)
    p.add_argument("--para-tokens", type=Path, required=True)
    p.add_argument("--zipformer-model", type=Path, required=True)
    p.add_argument("--zipformer-tokens", type=Path, required=True)
    p.add_argument("--pkufool-ctc-model", type=Path, required=True)
    p.add_argument("--pkufool-tokens", type=Path, required=True)
    p.add_argument("--pkufool-vocab", type=Path, required=True)
    p.add_argument("--pkufool-encoder", type=Path, required=True)
    p.add_argument("--pkufool-decoder", type=Path, required=True)
    p.add_argument("--pkufool-joiner", type=Path, required=True)
    p.add_argument("--small-bilingual-dir", type=Path, required=True)
    p.add_argument("--vad-model", type=Path, required=True)
    p.add_argument("--wav-dir", type=Path, required=True)
    p.add_argument("--output", type=Path, required=True)
    args = p.parse_args()

    results = []
    for name in ("zh.wav", "en.wav"):
        audio = load_audio(args.wav_dir / name)
        for min_silence in (0.10, 0.25, 0.40):
            result = simulate_sensevoice(
                args.sense_model, args.sense_tokens, args.vad_model, audio, min_silence
            )
            metric, rate = error_rate(name, result["text"])
            result.update({"wav": name, "metric": metric, "error_rate": rate})
            results.append(result)
        result = simulate_paraformer(
            args.para_encoder, args.para_decoder, args.para_tokens, audio
        )
        metric, rate = error_rate(name, result["text"])
        result.update({"wav": name, "metric": metric, "error_rate": rate})
        results.append(result)
        result = simulate_pkufool_zipformer_ctc(
            args.pkufool_ctc_model, args.pkufool_tokens, args.pkufool_vocab, audio
        )
        metric, rate = error_rate(name, result["text"])
        result.update({"wav": name, "metric": metric, "error_rate": rate})
        results.append(result)
        for decoding_method in ("greedy_search", "modified_beam_search"):
            result = simulate_pkufool_transducer(
                args.pkufool_encoder, args.pkufool_decoder, args.pkufool_joiner,
                args.pkufool_tokens, args.pkufool_vocab, audio, decoding_method
            )
            metric, rate = error_rate(name, result["text"])
            result.update({"wav": name, "metric": metric, "error_rate": rate})
            results.append(result)
        legacy_dir = args.small_bilingual_dir
        result = simulate_official_small_bilingual_zipformer(
            legacy_dir / "encoder-epoch-99-avg-1.int8.onnx",
            legacy_dir / "decoder-epoch-99-avg-1.onnx",
            legacy_dir / "joiner-epoch-99-avg-1.int8.onnx",
            legacy_dir / "tokens.txt",
            audio,
        )
        metric, rate = error_rate(name, result["text"])
        result.update({"wav": name, "metric": metric, "error_rate": rate})
        results.append(result)
        # The Sherpa Zipformer Small CTC package is Mandarin-only; do not score it on English.
        if name == "zh.wav":
            result = simulate_zipformer_ctc(
                args.zipformer_model, args.zipformer_tokens, audio
            )
            metric, rate = error_rate(name, result["text"])
            result.update({"wav": name, "metric": metric, "error_rate": rate})
            results.append(result)

    lines = [
        "# Real-time paced ASR simulation", "",
        "- sherpa-onnx 1.13.8 on GitHub Actions Linux x86_64; not an Android device test.",
        "- 100 ms microphone chunks are delivered in real time by a producer thread.",
        "- SenseVoice uses the official Sherpa simulated-streaming pattern: Silero VAD plus repeated offline decoding of the growing utterance every 200 ms, then a final VAD segment decode.",
        "- Paraformer uses the current Trime online recognizer with 100 ms chunks and the fork's endpoint silence settings.",
        "- Zipformer Small CTC uses its native online recognizer with 100 ms chunks and matching endpoint silence settings.",
        "- 1.5 seconds of trailing silence is appended to allow endpoint finalization.",
        "- First partial and final times are measured from the beginning of the clip; accumulated decode elapsed time is wall-clock inference time, not process CPU time.\n- CER/WER normalize common Chinese numeral glyphs and English number words to digits before scoring.",
        "",
        "| Clip | Engine | First partial (ms) | Final (ms) | Decode calls | Accumulated decode elapsed (s) | Error rate |",
        "|---|---|---:|---:|---:|---:|---:|",
    ]
    for r in results:
        first = "none" if r["first_partial_ms"] is None else f"{r['first_partial_ms']:.0f}"
        lines.append(
            f"| {r['wav']} | {r['engine']} | {first} | {r['final_ms']:.0f} | "
            f"{r['decode_calls']} | {r['decode_elapsed_seconds']:.3f} | "
            f"{r['metric']} {r['error_rate']:.3f} |"
        )
    lines += ["", "## Final transcripts", ""]
    for r in results:
        lines += [f"### {r['wav']} — {r['engine']}", "", r["text"] or "(empty result)", ""]
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text("\n".join(lines), encoding="utf-8")
    print("\n".join(lines))


if __name__ == "__main__":
    main()
