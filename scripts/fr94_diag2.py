"""Second FR94 check: untitled continuation parts.  Usage: python scripts/fr94_diag2.py data/fr94"""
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
TAGS = re.compile(r"<([A-Z][A-Z0-9]*)>")

docs, order = {}, []
for d, _, files in os.walk(root):
    for f in sorted(files):
        if f.lower().startswith("read") or f.startswith("."): continue
        txt = open(os.path.join(d, f), encoding="latin-1").read()
        for b in DOC.findall(txt):
            no, par = tag(b, "DOCNO"), tag(b, "PARENT")
            m = ITAG56.search(b)
            t = bool(clean(tag(b, "DOCTITLE")) or (m and clean(m.group(1))))
            docs[no] = dict(no=no, par=par, t=t, b=b, header="PJG ITAG l=90" in b and par == no)
            order.append(no)

titled = [d for d in docs.values() if d["t"]]
print("titled docs:", len(titled), "| of which PARENT == DOCNO:", sum(d["par"] == d["no"] for d in titled))
bad = [d for d in docs.values() if not d["t"] and d["par"] and d["par"] != d["no"] and not docs.get(d["par"], {}).get("t")]
print("untitled parts with untitled parent:", len(bad))
print("  parent is the issue cover page:", sum(docs.get(d["par"], {}).get("header", False) for d in bad))
print("  parent not found in corpus:", sum(d["par"] not in docs for d in bad))
# does the previous DOC in file order with the same parent have a title?
idx = {n: i for i, n in enumerate(order)}
prev_titled = 0
for d in bad:
    i = idx[d["no"]] - 1
    while i >= 0 and not docs[order[i]]["t"] and docs[order[i]]["par"] == d["par"]: i -= 1
    if i >= 0 and docs[order[i]]["t"] and docs[order[i]]["par"] == d["par"]: prev_titled += 1
print("  an earlier DOC with the same parent has a title:", prev_titled)
def lv(ds): return collections.Counter(l for d in ds for l in set(ITAG_L.findall(d["b"]))).most_common(15)
print("ITAG levels, titled docs:  ", lv(titled))
print("ITAG levels, bad parts:    ", lv(bad))
print("SGML tags, titled docs:    ", collections.Counter(t for d in titled for t in set(TAGS.findall(d["b"]))).most_common(20))
print("SGML tags, bad parts:      ", collections.Counter(t for d in bad for t in set(TAGS.findall(d["b"]))).most_common(20))
print("parent DOCNO samples:", [(d["no"], d["par"]) for d in bad[:8]])
for d in bad[:2] + bad[len(bad)//2:len(bad)//2+1]:
    print("=" * 70, d["no"], "parent", d["par"]); print(d["b"][:1500])
