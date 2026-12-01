#!/usr/bin/env python3
"""Sinh file từ đồng nghĩa nghề nghiệp Việt-Anh (Solr format) từ Wikidata + override.

Chạy: python3 -I scripts/synonyms/build_synonyms.py [--offline] [--es URL] [--index jobs]
Chỉ đọc ES (_count). Xem README.md.
"""
import argparse
import datetime
import json
import os
import re
import sys
import time
import unicodedata
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
SNAPSHOT = os.path.join(HERE, "data", "wikidata_occupations.json")
OVERRIDE = os.path.join(HERE, "synonyms_override.txt")
OUTPUT = os.path.normpath(os.path.join(HERE, "..", "..", "src", "main", "resources", "search", "synonyms_vi_en.txt"))
ENDPOINT = "https://query.wikidata.org/sparql"
USER_AGENT = "jobbeacon-synonyms-script/1.0"

SPARQL_TEMPLATE = """
SELECT ?o ?vi (GROUP_CONCAT(DISTINCT ?va;separator="|") AS ?viAlt)
       ?en (GROUP_CONCAT(DISTINCT ?ea;separator="|") AS ?enAlt)
       (GROUP_CONCAT(DISTINCT ?isco;separator="|") AS ?iscos)
WHERE {
  %s
  ?o rdfs:label ?vi FILTER(lang(?vi) = "vi")
  OPTIONAL { ?o rdfs:label ?en FILTER(lang(?en) = "en") }
  OPTIONAL { ?o skos:altLabel ?va FILTER(lang(?va) = "vi") }
  OPTIONAL { ?o skos:altLabel ?ea FILTER(lang(?ea) = "en") }
  OPTIONAL { ?o wdt:P952 ?isco }
}
GROUP BY ?o ?vi ?en
"""
# occupation (Q12737077), profession (Q28640), mọi item có mã ISCO-08 (P952).
# Chạy tách từng truy vấn (gộp UNION bị 504), nghỉ giữa các lần vì WDQS giới hạn tốc độ.
SELECTORS = [
    "?o wdt:P31/wdt:P279* wd:Q12737077 .",
    "?o wdt:P31/wdt:P279* wd:Q28640 .",
    "?o wdt:P952 [] .",
]
PAUSE_SECONDS = 65

# Từ/cụm quá chung hoặc đa nghĩa: không dùng làm vế đồng nghĩa.
GENERIC_TERMS = {
    "nhan vien", "ky su", "chuyen vien", "quan ly", "giam doc", "truong phong", "tro ly",
    "leader", "staff", "manager", "director", "assistant", "worker", "officer", "agent",
    "specialist", "engineer", "employee", "nguoi", "tho", "nghe", "cong nhan", "lao dong",
    "chu", "sep", "boss", "head", "chief", "expert", "chuyen gia", "consultant", "tu van",
    "operator", "van hanh", "partner", "doi tac", "member", "thanh vien", "lead",
    "hr", "hrm", "it", "pr", "ceo", "cto", "cfo", "pm", "ba", "qa", "qc", "ai",
    "artist", "writer", "player", "user", "owner", "author", "creator", "maker",
}
# Nhãn nhiễu đã thấy (fold) hoặc từ dễ khớp nhầm.
STOP_TERMS = {
    "tay lai lua", "tai xe chuyen tau thoat", "lai phu", "co giao", "thay giao",
    "nha giao", "ban", "sales", "nguoi ban hang", "thu", "lai",
    # từ đơn/cụm đa nghĩa trong tin tuyển dụng
    "host", "model", "editor", "don", "dich", "nong", "linh", "customer", "server", "cao",
    "nhan vien ban", "ca nhan", "driver", "coach", "executive", "cong cong", "president",
}
MAX_WORDS = 4
# QID không phải nghề trong ngữ cảnh tuyển dụng hoặc gộp sai nghĩa (rà tay sau mỗi lần chạy).
STOP_QIDS = {
    "Q34168", "Q19705074", "Q1255921", "Q835173", "Q179294", "Q24841818", "Q3400985",
    "Q130529307", "Q2378505", "Q4991371", "Q1630100", "Q1308239", "Q22855", "Q472898",
    "Q191808", "Q1126165", "Q171692", "Q4947495", "Q103163", "Q2309900", "Q48282",
    "Q13590141", "Q2722764", "Q947873", "Q23016178", "Q978044", "Q43845", "Q1017553",
    "Q656823", "Q2305987", "Q628099", "Q41583", "Q1150166",
}


def fold(text):
    text = text.replace("đ", "d").replace("Đ", "D")
    text = unicodedata.normalize("NFD", text)
    text = "".join(c for c in text if unicodedata.category(c) != "Mn")
    text = text.lower()
    text = re.sub(r"[^a-z0-9+#]+", " ", text)
    return " ".join(text.split())


def run_sparql(query):
    body = urllib.parse.urlencode({"query": query, "format": "json"}).encode()
    req = urllib.request.Request(ENDPOINT, data=body, method="POST", headers={
        "User-Agent": USER_AGENT, "Accept": "application/sparql-results+json",
        "Content-Type": "application/x-www-form-urlencoded"})
    with urllib.request.urlopen(req, timeout=120) as resp:
        return json.load(resp)["results"]["bindings"]


def fetch_wikidata():
    rows = {}
    for i, sel in enumerate(SELECTORS):
        if i:
            time.sleep(PAUSE_SECONDS)
        for row in run_sparql(SPARQL_TEMPLATE % sel):
            rows.setdefault((row["o"]["value"], row.get("en", {}).get("value", "")), row)
        print(f"sparql {i + 1}/{len(SELECTORS)}: {len(rows)} rows", file=sys.stderr)
    data = {"_snapshot_date": datetime.date.today().isoformat(), "_selectors": SELECTORS,
            "results": {"bindings": list(rows.values())}}
    os.makedirs(os.path.dirname(SNAPSHOT), exist_ok=True)
    with open(SNAPSHOT, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=0)
    return data


def load_wikidata(offline):
    if offline:
        with open(SNAPSHOT, encoding="utf-8") as f:
            return json.load(f)
    return fetch_wikidata()


class EsCounter:
    def __init__(self, base, index):
        self.url = base.rstrip("/") + "/" + index + "/_count"
        self.cache = {}

    def count(self, term, fields=("title", "description")):
        key = (term, fields)
        if key not in self.cache:
            body = {"query": {"bool": {"should": [
                {"match_phrase": {f: term}} for f in fields
            ], "minimum_should_match": 1}}}
            req = urllib.request.Request(self.url, data=json.dumps(body).encode(),
                                         headers={"Content-Type": "application/json"}, method="POST")
            with urllib.request.urlopen(req, timeout=30) as resp:
                self.cache[key] = json.load(resp)["count"]
        return self.cache[key]

    def title_count(self, term):
        return self.count(term, ("title",))


def term_ok(term):
    if not term or term in GENERIC_TERMS or term in STOP_TERMS:
        return False
    words = term.split()
    if len(words) > MAX_WORDS:
        return False
    if len(term) < 3:
        return False
    return not term.isdigit()


def wikidata_groups(data, counter, rejected):
    """Nhóm theo QID. Nhãn chính (vi/en) giữ nếu hợp lệ; altLabel chỉ giữ khi có trong job thật
    và (nhiều từ hoặc có trong title) để tránh từ đơn đa nghĩa (editor, host, model...).
    Nhóm giữ khi còn >= 2 cách gọi và >= 1 cách gọi xuất hiện trong title job."""
    groups = []
    for row in data["results"]["bindings"]:
        qid = row["o"]["value"].rsplit("/", 1)[-1]
        if qid in STOP_QIDS:
            rejected.append((qid, [], "STOP_QIDS"))
            continue
        primary = [fold(row.get(k, {}).get("value", "")) for k in ("vi", "en")]
        alts = []
        for key in ("viAlt", "enAlt"):
            alts += [fold(s) for s in row.get(key, {}).get("value", "").split("|") if s]
        terms = []
        for t in primary:
            if term_ok(t) and t not in terms:
                terms.append(t)
        for t in alts:
            if not term_ok(t) or t in terms or not counter.count(t):
                continue
            if len(t.split()) > 1 or counter.title_count(t):
                terms.append(t)
        if len(terms) < 2:
            rejected.append((qid, terms, "< 2 cách gọi"))
            continue
        counts = {t: counter.count(t) for t in terms}
        if not any(counter.title_count(t) for t in terms):
            rejected.append((qid, terms, "không cách gọi nào có trong title"))
            continue
        iscos = row.get("iscos", {}).get("value", "")
        groups.append({"id": qid, "terms": terms, "counts": counts, "isco": iscos})
    return groups


def override_groups(counter):
    groups = []
    with open(OVERRIDE, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.split("#", 1)[0].strip()
            if not line:
                continue
            terms = []
            for r in line.split(","):
                t = fold(r)
                if t and t not in terms:
                    terms.append(t)
            counts = {t: counter.count(t) for t in terms}
            if len(terms) < 2 or not any(counts.values()):
                print(f"override dòng {n} bị bỏ: {counts}", file=sys.stderr)
                continue
            groups.append({"id": "override-" + terms[0].replace(" ", "-"), "terms": terms, "counts": counts, "isco": ""})
    return groups


def merge(groups, rejected):
    """Bỏ nhóm trùng hoặc là tập con của nhóm khác (giữ nhóm lớn hơn)."""
    groups = sorted(groups, key=lambda g: -len(g["terms"]))
    kept = []
    for g in groups:
        s = set(g["terms"])
        dup = next((k for k in kept if s <= set(k["terms"])), None)
        if dup:
            rejected.append((g["id"], g["terms"], f"tập con của {dup['id']}"))
            continue
        kept.append(g)
    return sorted(kept, key=lambda g: g["terms"][0])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--offline", action="store_true", help="dùng snapshot data/wikidata_occupations.json")
    ap.add_argument("--es", default="http://localhost:9200")
    ap.add_argument("--index", default="jobs")
    ap.add_argument("--report", help="ghi JSON thống kê (nhóm giữ/bỏ) ra file này")
    args = ap.parse_args()

    data = load_wikidata(args.offline)
    counter = EsCounter(args.es, args.index)
    rejected = []
    wd = wikidata_groups(data, counter, rejected)
    ov = override_groups(counter)
    groups = merge(wd + ov, rejected)

    snap = data.get("_snapshot_date", "unknown")
    lines = [
        "# Từ đồng nghĩa nghề nghiệp Việt-Anh (Solr format, đã fold: lowercase, bỏ dấu, đ->d).",
        "# Sinh bởi scripts/synonyms/build_synonyms.py - KHÔNG sửa tay, sửa synonyms_override.txt rồi chạy lại.",
        f"# Nguồn 1: Wikidata (CC0 1.0), snapshot {snap}. Mỗi dòng: \"a, b, c # <id>\" (id = QID hoặc override-<slug>).",
        "# Nguồn 2: scripts/synonyms/synonyms_override.txt (bổ sung thủ công, id = override-<slug vế đầu>).",
        f"# Lọc theo dữ liệu job thật: index '{args.index}', {len(wd)} nhóm Wikidata + {len(ov)} override -> {len(groups)} nhóm.",
    ]
    for g in groups:
        meta = "#" + (f" isco={g['isco']}" if g["isco"] else "")
        meta += " jobs: " + ", ".join(f"{t}={g['counts'][t]}" for t in g["terms"])
        lines += [meta, ", ".join(g["terms"]) + f" # {g['id']}"]
    os.makedirs(os.path.dirname(OUTPUT), exist_ok=True)
    with open(OUTPUT, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print(f"wikidata rows={len(data['results']['bindings'])} wd_groups={len(wd)} override={len(ov)} "
          f"final={len(groups)} rejected={len(rejected)} -> {OUTPUT}")
    if args.report:
        with open(args.report, "w", encoding="utf-8") as f:
            json.dump({"kept": groups, "rejected": rejected}, f, ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
