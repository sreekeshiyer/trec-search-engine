"""Why do FR94 documents have no title?  Usage: python scripts/fr94_diag.py data/fr94"""
import collections, os, re, sys

root = sys.argv[1] if len(sys.argv) > 1 else "data/fr94"
DOC = re.compile(r"<DOC>(.*?)</DOC>", re.S | re.I)
def tag(b, t):
    m = re.search(rf"<{t}>(.*?)</{t}>", b, re.S | re.I)
    return m.group(1).strip() if m else ""
def clean(s):
    return " ".join(re.sub(r"<[^>]*>", " ", re.sub(r"<!--.*?-->", " ", s, flags=re.S)).split())
ITAG56 = re.compile(r"<!--\s*PJG ITAG l=56\b[^>]*-->(.*?)<!--\s*PJG /ITAG\s*-->", re.S | re.I)
ITAG_L = re.compile(r"<!--\s*PJG ITAG l=(\d+)", re.I)

docs = []   # (docno, parent, titled, empty_text, block)
for d, _, files in os.walk(root):
    for f in sorted(files):
        if f.lower().startswith("read") or f.startswith("."): continue
        txt = open(os.path.join(d, f), encoding="latin-1").read()
        for b in DOC.findall(txt):
            docno, parent = tag(b, "DOCNO"), tag(b, "PARENT")
            m = ITAG56.search(b)
            titled = bool(clean(tag(b, "DOCTITLE")) or (m and clean(m.group(1))))
            docs.append((docno, parent, titled, not clean(tag(b, "TEXT")), b))

titled = {d[0] for d in docs if d[2]}
none = [d for d in docs if not d[2]]
child = [d for d in none if d[1] and d[1] != d[0]]
own = [d for d in none if not (d[1] and d[1] != d[0])]
print(f"docs {len(docs):,} | no title {len(none):,}")
print(f"  continuation parts (PARENT != DOCNO): {len(child):,}  (parent has a title: {sum(d[1] in titled for d in child):,})")
print(f"  standalone (PARENT == DOCNO or none):  {len(own):,}  (of which empty text: {sum(d[3] for d in own):,})")
print(f"parents shared by >1 DOC: {sum(1 for c in collections.Counter(d[1] for d in docs).values() if c > 1):,}")
lv = collections.Counter(l for d in own for l in set(ITAG_L.findall(d[4])))
print("ITAG levels in standalone untitled docs (docs containing level):", lv.most_common(12))
for d in [x for x in own if not x[3]][:3]:
    print("=" * 70, d[0]); print(d[4][:1200])
