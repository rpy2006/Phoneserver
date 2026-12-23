#!/usr/bin/env python3
"""Regenerate web/data/docs.js from the canonical Markdown docs.

Key format: path relative to the repository root without the .md suffix
(for example "docs/api/http-api"), matching the links used by index.html.
Two legacy flat aliases ("remote-access", "remote-api") are preserved.
"""
import json, os, re

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
OUT = os.path.join(ROOT, "web", "data", "docs.js")


def collect():
    files = []
    for dirpath, _, names in os.walk(os.path.join(ROOT, "docs")):
        for name in sorted(names):
            if name.endswith(".md"):
                files.append(os.path.relpath(os.path.join(dirpath, name), ROOT))
    files.sort()
    files.insert(0, "README.md")
    data = {}
    for rel in files:
        text = open(os.path.join(ROOT, rel), encoding="utf-8").read()
        m = re.search(r"^#\s+(.+)$", text, re.M)
        name = m.group(1).strip() if m else rel[:-3]
        data[rel[:-3]] = {"name": name, "filename": os.path.basename(rel), "content": text}
    for alias, target in [("remote-access", "docs/features/remote-access"),
                          ("remote-api", "docs/api/remote-api")]:
        if target in data:
            data[alias] = data[target]
    return data


def main():
    data = collect()
    with open(OUT, "w", encoding="utf-8") as out:
        out.write("window.DOCS_DATA = " + json.dumps(data, ensure_ascii=False, indent=2, sort_keys=True) + ";\n")
    print(f"wrote {OUT}: {len(data)} entries")


if __name__ == "__main__":
    main()
