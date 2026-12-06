"""Competition-safe source packager with automated secret-leak & path audit.

Usage:
    python scripts/package_contest.py
    python scripts/package_contest.py --output dist/LifePilot-submission.zip
"""
from __future__ import annotations

import argparse
import re
import sys
import zipfile
from datetime import date
from pathlib import Path

EXCLUDED_DIRS = {
    '.git', '.venv', '.tools', '.gradle', '.idea', '.pytest_cache',
    '__pycache__', 'node_modules', 'build', 'dist', 'test-results', 'playwright-report',
}
EXCLUDED_FILES = {
    '.env', 'local.properties', 'dev.ps1',
}
EXCLUDED_SUFFIXES = {
    '.pyc', '.pyo', '.log', '.apk', '.aab', '.keystore', '.jks', '.zip',
}
TEXT_SUFFIXES = {
    '.py', '.kt', '.kts', '.java', '.js', '.mjs', '.cjs', '.ts', '.css', '.html',
    '.xml', '.json', '.md', '.txt', '.yml', '.yaml', '.toml', '.properties', '.example', '.ps1', '.sh',
}

# Blocking patterns: real secrets MUST never enter a contest or teammate package.
SECRET_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    ('OpenAI/DeepSeek API key', re.compile(r'\bsk-[A-Za-z0-9]{20,}\b')),
    ('AWS Access Key', re.compile(r'\bAKIA[0-9A-Z]{16}\b')),
    ('GitHub Personal Token', re.compile(r'\bghp_[A-Za-z0-9]{30,}\b')),
    ('Private Key PEM', re.compile(r'-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----')),
    ('Non-placeholder PostgreSQL password', re.compile(r'postgresql://[^:\s]+:(?!REPLACE_PASSWORD)[^@\s]+@')),
)

# Advisory patterns: personal local machine paths worth reviewing before blind-review submission.
PATH_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    ('Windows user/local path', re.compile(r'[A-Za-z]:\\(?:Users|文档|桌面)\\[^\s\'"`]+')),
)


def is_excluded(rel: Path, lean: bool = False) -> bool:
    if any(part in EXCLUDED_DIRS for part in rel.parts):
        return True
    if rel.name in EXCLUDED_FILES:
        return True
    if rel.suffix.lower() in EXCLUDED_SUFFIXES:
        return True
    if lean and (
        rel.as_posix().startswith('docs/competition/official/')
        or rel.as_posix().startswith('docs/previews/')
    ):
        return True
    return False


def collect_files(root: Path, lean: bool = False) -> list[Path]:
    files: list[Path] = []
    for path in sorted(root.rglob('*')):
        if not path.is_file():
            continue
        rel = path.relative_to(root)
        if is_excluded(rel, lean=lean):
            continue
        files.append(path)
    return files


def audit_files(root: Path, files: list[Path]) -> tuple[list[str], list[str]]:
    secret_hits: list[str] = []
    advisory_hits: list[str] = []

    for path in files:
        rel = path.relative_to(root).as_posix()
        if path.suffix.lower() not in TEXT_SUFFIXES and path.name not in ('.gitignore', '.env.example'):
            continue
        # Skip scanning regex definitions inside this packaging script itself
        if rel == 'scripts/package_contest.py':
            continue
        try:
            content = path.read_text(encoding='utf-8', errors='replace')
        except OSError:
            continue
        for lineno, line in enumerate(content.splitlines(), start=1):
            for label, pattern in SECRET_PATTERNS:
                if pattern.search(line):
                    secret_hits.append(f'{rel}:{lineno} [{label}]')
            for label, pattern in PATH_PATTERNS:
                if pattern.search(line):
                    advisory_hits.append(f'{rel}:{lineno} [{label}]')
    return secret_hits, advisory_hits


def main() -> int:
    parser = argparse.ArgumentParser(description='Audit and package LifePilot for competition submission.')
    parser.add_argument('--output', type=Path, default=None, help='Output zip path (default: dist/LifePilot-Contest-Submission-<date>.zip)')
    parser.add_argument('--strict-paths', action='store_true', help='Fail if advisory local Windows paths are found in docs/files.')
    parser.add_argument('--lean', action='store_true', help='Exclude large downloaded official docs and historical UI previews for compact portal upload.')
    args = parser.parse_args()

    root = Path(__file__).resolve().parent.parent
    files = collect_files(root, lean=args.lean)
    secret_hits, advisory_hits = audit_files(root, files)

    print(f'Scanned {len(files)} clean candidate files under {root.name}/')
    if secret_hits:
        print('\n[BLOCKED] Potential secrets detected — packaging aborted:')
        for hit in secret_hits:
            print(f'  - {hit}')
        return 2

    print('[PASS] Secret leak check: 0 secrets found (.env / local.properties / keys excluded)')
    if advisory_hits:
        print(f'[INFO] Advisory local-path references ({len(advisory_hits)} hits, review before blind submission):')
        for hit in advisory_hits[:15]:
            print(f'  - {hit}')
        if len(advisory_hits) > 15:
            print(f'  ... and {len(advisory_hits) - 15} more')
        if args.strict_paths:
            return 3
    else:
        print('[PASS] Local path check: 0 machine-specific paths found')

    out_path = args.output or (root / 'dist' / f'LifePilot-Contest-Submission-{date.today().isoformat()}.zip')
    if not out_path.is_absolute():
        out_path = root / out_path
    out_path.parent.mkdir(parents=True, exist_ok=True)

    with zipfile.ZipFile(out_path, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        for path in files:
            rel = path.relative_to(root).as_posix()
            zf.write(path, arcname=f'LifePilot/{rel}')

    size_mb = out_path.stat().st_size / (1024 * 1024)
    print(f'\n[OK] Packaged {len(files)} files -> {out_path} ({size_mb:.2f} MB)')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
