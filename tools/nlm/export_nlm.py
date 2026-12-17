"""Export a trained tiny LM and its SentencePiece tokenizer to the app's model file (#489).

The file is what engine/nlm/NeuralModel.kt reads (all little-endian):

  "TGNLM" 0x01                                    magic + format version
  int32 vocab, d, layers, heads, ff, max_len
  int32 n_pieces; n x (uint16 utf8 length, utf8 bytes, float32 score, int8 type)
  tok: int8[vocab*d] + float32[vocab]             per-row scales (the head is tied to it)
  pos: float32[max_len*d]
  per layer: ln1 w,b | qkv int8+scales, bias | proj int8+scales, bias | ln2 w,b
             | fc1 int8+scales, bias | fc2 int8+scales, bias
  final ln w,b
  "END"

Linear weights are [out, in] with one symmetric int8 scale per output row. The script also
writes fixtures for the Kotlin parity tests: tokenizer ids of a few lines and the next-token
top-5 of the quantized model, computed here with numpy.

usage: python -I -X utf8 export_nlm.py MODEL.pt SP.model OUT.nlm FIXTURE.txt [SENTENCES.txt]
"""
import struct
import sys
from pathlib import Path

import numpy as np
import sentencepiece as spm
import torch

MAGIC = b"TGNLM\x01"
BOS = 2


def quantize(w: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Symmetric per-row int8: w ~= q * scale[:, None]."""
    scale = np.abs(w).max(axis=1) / 127.0
    scale[scale == 0] = 1.0
    q = np.clip(np.rint(w / scale[:, None]), -127, 127).astype(np.int8)
    return q, scale.astype(np.float32)


class Writer:
    def __init__(self):
        self.parts: list[bytes] = []

    def ints(self, *v: int) -> None:
        self.parts.append(struct.pack(f"<{len(v)}i", *v))

    def floats(self, a: np.ndarray) -> None:
        self.parts.append(np.ascontiguousarray(a, dtype="<f4").tobytes())

    def qmat(self, w: np.ndarray) -> np.ndarray:
        q, s = quantize(w)
        self.parts.append(np.ascontiguousarray(q).tobytes())
        self.floats(s)
        return q.astype(np.float32) * s[:, None]  # what the app computes with

    def raw(self, b: bytes) -> None:
        self.parts.append(b)


def export(ckpt: Path, sp_path: Path, out: Path) -> dict:
    ck = torch.load(ckpt, map_location="cpu", weights_only=True)
    c, st = ck["config"], {k: v.float().numpy() for k, v in ck["state"].items()}
    assert c["kind"] == "gpt" and not c.get("lora_rank"), "only the base TinyGPT is supported"
    sp = spm.SentencePieceProcessor(model_file=str(sp_path))
    assert sp.get_piece_size() == c["vocab"]
    w = Writer()
    w.raw(MAGIC)
    w.ints(c["vocab"], c["d"], c["layers"], c["heads"], c["ff"], c["max_len"])
    w.ints(sp.get_piece_size())
    for i in range(sp.get_piece_size()):
        b = sp.id_to_piece(i).encode("utf-8")
        kind = 2 if sp.is_unknown(i) else 3 if sp.is_control(i) else 6 if sp.is_byte(i) else 5 if sp.is_unused(i) else 1
        w.raw(struct.pack("<H", len(b)) + b + struct.pack("<fb", sp.get_score(i), kind))
    deq = {"tok": w.qmat(st["tok.weight"])}
    w.floats(st["pos.weight"])
    deq["pos"] = st["pos.weight"]
    for n in range(c["layers"]):
        p = f"blocks.{n}."
        for name in ("ln1", "qkv", "proj", "ln2", "fc1", "fc2"):
            if name.startswith("ln"):
                w.floats(st[p + name + ".weight"])
                w.floats(st[p + name + ".bias"])
                deq[p + name] = (st[p + name + ".weight"], st[p + name + ".bias"])
            else:
                mat = w.qmat(st[p + name + ".base.weight"])
                w.floats(st[p + name + ".base.bias"])
                deq[p + name] = (mat, st[p + name + ".base.bias"])
    w.floats(st["ln.weight"])
    w.floats(st["ln.bias"])
    deq["ln"] = (st["ln.weight"], st["ln.bias"])
    w.raw(b"END")
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(b"".join(w.parts))
    return {"config": c, "deq": deq, "sp": sp}


def layer_norm(x, wb):
    m = x.mean(-1, keepdims=True)
    v = ((x - m) ** 2).mean(-1, keepdims=True)
    return (x - m) / np.sqrt(v + 1e-5) * wb[0] + wb[1]


def gelu(x):
    from math import erf, sqrt
    return 0.5 * x * (1.0 + np.vectorize(lambda z: erf(z / sqrt(2.0)))(x))


def forward(m: dict, ids: list[int]) -> np.ndarray:
    """Log-probs of the next token after [ids], with the dequantized weights (numpy reference)."""
    c, p = m["config"], m["deq"]
    d, h = c["d"], c["heads"]
    x = p["tok"][ids] + p["pos"][: len(ids)]
    t = len(ids)
    mask = np.triu(np.full((t, t), -np.inf), 1)
    for n in range(c["layers"]):
        b = f"blocks.{n}."
        qkv = layer_norm(x, p[b + "ln1"]) @ p[b + "qkv"][0].T + p[b + "qkv"][1]
        q, k, v = np.split(qkv, 3, axis=1)
        heads = []
        for j in range(h):
            s = slice(j * d // h, (j + 1) * d // h)
            a = q[:, s] @ k[:, s].T / np.sqrt(d // h) + mask
            a = np.exp(a - a.max(-1, keepdims=True))
            heads.append((a / a.sum(-1, keepdims=True)) @ v[:, s])
        x = x + np.concatenate(heads, 1) @ p[b + "proj"][0].T + p[b + "proj"][1]
        f = gelu(layer_norm(x, p[b + "ln2"]) @ p[b + "fc1"][0].T + p[b + "fc1"][1])
        x = x + f @ p[b + "fc2"][0].T + p[b + "fc2"][1]
    logits = layer_norm(x, p["ln"])[-1] @ p["tok"].T
    return logits - np.log(np.exp(logits - logits.max()).sum()) - logits.max()


def fixtures(m: dict, lines: list[str]) -> list[str]:
    """Per line: its text, its ids, then the quantized model's top 5 next pieces and their log-probs."""
    sp = m["sp"]
    out = []
    for line in lines:
        ids = sp.encode(line)
        lp = forward(m, [BOS] + ids)
        top = np.argsort(-lp)[:5]
        out.append("\t".join([line, " ".join(map(str, ids)), " ".join(map(str, top.tolist())),
                              " ".join(f"{float(lp[i]):.4f}" for i in top)]))
    return out


def main() -> None:
    ckpt, sp_path, out, fix = map(Path, sys.argv[1:5])
    lines = Path(sys.argv[5]).read_text(encoding="utf-8").split("\n") if len(sys.argv) > 5 else []
    m = export(ckpt, sp_path, out)
    fix.parent.mkdir(parents=True, exist_ok=True)
    fix.write_text("\n".join(fixtures(m, [x for x in lines if x.strip()])) + "\n", encoding="utf-8")
    print(f"{out.name}: {out.stat().st_size} bytes")


if __name__ == "__main__":
    main()
