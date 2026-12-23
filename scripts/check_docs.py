#!/usr/bin/env python3
import os, re, sys
root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
docs = os.path.join(root, "docs")
errors = []
checked = 0
link_re = re.compile(r"\[[^\]]+\]\(([^)]+)\)")
for dirpath, _, files in os.walk(docs):
    for name in sorted(files):
        if not name.endswith(".md"):
            continue
        path = os.path.join(dirpath, name)
        checked += 1
        text = open(path, encoding="utf-8", errors="ignore").read()
        if not text.strip():
            errors.append(f"EMPTY: {os.path.relpath(path, root)}")
        for m in link_re.finditer(text):
            target = m.group(1).strip()
            if not target or target.startswith(("http://","https://","mailto:","#")):
                continue
            target = target.split("#",1)[0].split("?",1)[0]
            if not target:
                continue
            resolved = os.path.join(root, target.lstrip("/")) if target.startswith("/") else os.path.normpath(os.path.join(dirpath, target))
            if not os.path.exists(resolved):
                errors.append(f"BROKEN: {os.path.relpath(path, root)} -> {target}")
readme = os.path.join(root, "README.md")
if os.path.exists(readme):
    checked += 1
    text = open(readme, encoding="utf-8", errors="ignore").read()
    for m in link_re.finditer(text):
        target = m.group(1).strip()
        if not target or target.startswith(("http://","https://","mailto:","#")):
            continue
        target = target.split("#",1)[0].split("?",1)[0]
        if not target:
            continue
        resolved = os.path.join(root, target.lstrip("/")) if target.startswith("/") else os.path.normpath(os.path.join(root, target))
        if not os.path.exists(resolved):
            errors.append(f"BROKEN: README.md -> {target}")
# Validate published docs bundle against canonical Markdown
bundle = os.path.join(root, "web", "data", "docs.js")
if os.path.exists(bundle):
    import json
    raw = open(bundle, encoding="utf-8").read()
    if not raw.startswith("window.DOCS_DATA = ") or not raw.rstrip().endswith(";"):
        errors.append("BUNDLE: web/data/docs.js has unexpected wrapper")
    else:
        try:
            data = json.loads(raw[len("window.DOCS_DATA = "):].rstrip().rstrip(";"))
        except Exception as ex:
            errors.append(f"BUNDLE: invalid JSON ({ex})")
            data = None
        if data is not None:
            for dirpath, _, files in os.walk(docs):
                for name in sorted(files):
                    if not name.endswith(".md"):
                        continue
                    path = os.path.join(dirpath, name)
                    key = os.path.relpath(path, root)[:-3]
                    content = open(path, encoding="utf-8").read()
                    entry = data.get(key)
                    if not entry:
                        errors.append(f"BUNDLE: missing key {key}")
                    elif entry.get("content") != content:
                        errors.append(f"BUNDLE: stale content for {key}")
            if os.path.exists(os.path.join(root, "README.md")):
                content = open(os.path.join(root, "README.md"), encoding="utf-8").read()
                if data.get("README", {}).get("content") != content:
                    errors.append("BUNDLE: stale content for README")

print(f"checked_md_files={checked}")
print(f"errors={len(errors)}")
for e in errors:
    print(e)
sys.exit(1 if errors else 0)
