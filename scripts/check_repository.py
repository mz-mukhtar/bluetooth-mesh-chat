#!/usr/bin/env python3
"""Phase-0 repository consistency check, standard library only; not a Bluetooth test."""
from pathlib import Path
import json
import re
import sys
root = Path(__file__).resolve().parent.parent
required = [
    "README.md", "AGENTS.md", "CLAUDE.md", ".gitignore",
    *[f"docs/{name}.md" for name in (
        "INDEX", "PROJECT_PLAN", "REQUIREMENTS", "RESEARCH", "DECISIONS",
        "ARCHITECTURE", "MESH_PROTOCOL", "SECURITY_DESIGN", "TEST_PLAN",
        "FIELD_TEST_GUIDE", "LOCAL_SETUP", "RISKS_AND_OPEN_QUESTIONS", "PROGRESS",
        "GROUP_DESIGN", "PUBLIC_CHANNELS")],
    "docs/decisions/ADR_TEMPLATE.md", "app/README.md",
    "prompts/README.md", "prompts/REVIEW.md",
    *[f"prompts/PHASE_{p:02}.md" for p in range(1, 9)],
    "tests/README.md", "tests/scenarios.json", "tests/evidence/TEMPLATE.md",
    "tests/evidence/METRICS_TEMPLATE.csv", "tests/evidence/phase-00-baseline.md",
]
errors = []
for f in required:
    if not (root / f).is_file() or (root / f).stat().st_size == 0:
        errors.append(f"Missing or empty: {f}")
checked = 0
for doc in sorted(root.rglob("*.md")):
    if any(part in {".git", ".gradle", "build"} for part in doc.relative_to(root).parts):
        continue
    for target in re.findall(r"\[[^\]]+\]\(([^)]+)\)", doc.read_text(encoding="utf-8")):
        if target.startswith(("http://", "https://", "mailto:", "#")):
            continue
        dest = target.split("#", 1)[0].strip()
        if dest:
            checked += 1
            if not (doc.parent / dest).exists():
                errors.append(f"Broken relative link: {doc.relative_to(root)} -> {target}")
requirements = (root / "docs/REQUIREMENTS.md").read_text(encoding="utf-8")
tests = (root / "docs/TEST_PLAN.md").read_text(encoding="utf-8")
for n in range(1, 26):
    if f"| R{n:02} |" not in requirements:
        errors.append(f"Missing requirement R{n:02}")
for n in range(1, 69):
    if f"| T{n:02} |" not in tests:
        errors.append(f"Missing test T{n:02}")
scenarios = json.loads((root / "tests/scenarios.json").read_text(encoding="utf-8"))
if len(scenarios.get("scenarios", [])) != 5:
    errors.append("Expected five conceptual topology scenarios")
for path, phrase in [
    ("AGENTS.md", "Direct peer delivery first"),
    ("docs/MESH_PROTOCOL.md", "Direct priority"),
    ("docs/SECURITY_DESIGN.md", "Do not claim forward secrecy"),
]:
    if phrase.lower() not in (root / path).read_text(encoding="utf-8").lower():
        errors.append(f"Baseline assertion missing: {path}: {phrase}")
if errors:
    print("\n".join(errors), file=sys.stderr)
    sys.exit(1)
print(f"PASS: {len(required)} required nonempty files; {checked} relative links; 25 requirement IDs; 68 test IDs; 5 scenario descriptions.")
print("PASS: Phase 0 documentation consistency only; Android build, radio tests and security tests NOT RUN.")
