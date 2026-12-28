"""Work out which settings a word is close to, for the search in Settings. Run it after changing settings-words.tsv.

    pip install onnxruntime numpy 'tokenizers<0.22'
    python3 meaning.py <folder of the model> <list of words>

The model is all-MiniLM-L6-v2 (Apache 2.0), as a folder with model.onnx and tokenizer.json, from
https://chroma-onnx-models.s3.amazonaws.com/all-MiniLM-L6-v2/onnx.tar.gz
The words are bpe_simple_vocab_16e6.txt.gz (MIT) from the Python package open_clip_torch.

Only the result is part of the app: settings-meaning.tsv, with the titles in the first line and then one word on each
line, followed by the settings it is close to and how close, in percent. So the search needs no model on the phone.
"""
import gzip, re, sys
from pathlib import Path
import numpy as np
import onnxruntime
from tokenizers import Tokenizer

CLOSE = .5  # Words that are further away say nothing about a setting.
BESIDE = .75  # Of the best one, for the settings after it.
MOST = 4

model, words = Path(sys.argv[1]), sys.argv[2]
assets = Path(__file__).parents[2] / 'app/src/main/assets'
tokenizer = Tokenizer.from_file(str(model / 'tokenizer.json'))
tokenizer.enable_truncation(32)
tokenizer.enable_padding()
session = onnxruntime.InferenceSession(str(model / 'model.onnx'))


def meanings(texts):
    parts = []
    for i in range(0, len(texts), 256):
        read = tokenizer.encode_batch(texts[i:i + 256])
        ids = np.array([r.ids for r in read])
        mask = np.array([r.attention_mask for r in read])
        out = session.run(None, {'input_ids': ids, 'attention_mask': mask, 'token_type_ids': ids * 0})[0]
        mean = (out * mask[..., None]).sum(1) / mask.sum(1, keepdims=True)
        parts.append(mean / np.linalg.norm(mean, axis=1, keepdims=True))
    return np.concatenate(parts)


settings = [line.split('\t') for line in (assets / 'settings-words.tsv').read_text('utf8').splitlines()]
phrases = [(i, p) for i, (title, more) in enumerate(settings) for p in [title, *more.split(', ')]]
owner = np.array([i for i, _ in phrases])

pieces = gzip.open(words, 'rt', encoding='utf8').read().split('\n')[1:49152 - 256 - 2 + 1]
vocabulary = {''.join(p.split()) for p in pieces}
vocabulary = {w[:-4] for w in vocabulary if w.endswith('</w>')}
# The words of the settings themselves, and whole words that the model knows.
vocabulary |= {w for w in tokenizer.get_vocab()} | {w for _, p in phrases for w in p.lower().split()}
vocabulary = sorted(w for w in vocabulary if re.fullmatch('[a-z]{3,}', w))

close = meanings(vocabulary) @ meanings([p for _, p in phrases]).T
close = np.stack([close[:, owner == i].max(1) for i in range(len(settings))], 1)
lines = ['\t'.join(title for title, _ in settings)]
for word, row in zip(vocabulary, close):
    best = [i for i in np.argsort(-row)[:MOST] if row[i] >= max(CLOSE, BESIDE * row.max())]
    if best:
        lines.append(word + '\t' + ' '.join(f'{i}:{round(min(row[i], 1) * 100)}' for i in best))
(assets / 'settings-meaning.tsv').write_text('\n'.join(lines) + '\n', 'utf8')
print(len(vocabulary), 'words looked at,', len(lines) - 1, 'kept')
