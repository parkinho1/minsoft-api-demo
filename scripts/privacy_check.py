#!/usr/bin/env python3
"""개인정보·실회사 문구 0건 검사 (CI: 매 push / PR).

공개 저장소에 실제 인물·회사·연락처 정보가 섞이지 않았는지 확인한다.

- 검사 패턴은 이 파일 자체가 오탐(자기 매칭)되지 않도록 정규식 문자 클래스로 적었다.
- 시드·예시의 연락처는 가상 번호 규칙(010-0000-00XX)만 허용한다.
- 통과하면 종료 코드 0, 걸리면 목록을 찍고 1.
"""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent.parent
SKIP_DIRS = {'.git', '.gradle', 'build', 'out', '.idea', 'node_modules'}
SKIP_SUFFIXES = {'.png', '.jpg', '.gif', '.jar', '.zip', '.class', '.ico', '.woff2'}

PATTERNS = [
    ("실 회사명(한글)", re.compile(r"민\s*소\s*프\s*트")),
    ("실명", re.compile(r"박\s*인\s*호")),
    ("전화번호 조각", re.compile(r"7\s*4\s*7\s*7")),
    ("메일 계정", re.compile(r"inhu\s*246", re.I)),
    ("메일 계정", re.compile(r"miss[l1]e", re.I)),
    ("실 회사명", re.compile(r"미래\s*에\s*셋")),
    ("실 회사명", re.compile(r"신\s*한\s*(?:은행|카드|증권|투자|금융|생명|저축)")),
    ("실 회사명", re.compile(r"(?<![가-힣])신\s*한(?![가-힣])")),
    ("지역·회사명", re.compile(r"여\s*의\s*도")),
]
PHONE = re.compile(r"010-\d{4}-\d{4}")
ALLOWED_PHONE = re.compile(r"^010-0000-00\d{2}$")


def main() -> int:
    hits = []
    scanned = 0
    for path in sorted(ROOT.rglob('*')):
        if not path.is_file():
            continue
        if any(part in SKIP_DIRS for part in path.relative_to(ROOT).parts):
            continue
        if path.suffix.lower() in SKIP_SUFFIXES:
            continue
        try:
            text = path.read_text(encoding='utf-8')
        except (UnicodeDecodeError, OSError):
            continue
        scanned += 1
        rel = path.relative_to(ROOT)
        for lineno, line in enumerate(text.splitlines(), 1):
            for label, pattern in PATTERNS:
                if pattern.search(line):
                    hits.append(f"{rel}:{lineno}: {label}")
            for phone in PHONE.findall(line):
                if not ALLOWED_PHONE.match(phone):
                    hits.append(f"{rel}:{lineno}: 가상 번호 규칙(010-0000-00XX) 밖의 번호 {phone}")

    if hits:
        print(f"privacy_check: {len(hits)} hit(s)", file=sys.stderr)
        for hit in hits:
            print("  " + hit, file=sys.stderr)
        return 1
    print(f"privacy_check: OK — {scanned} files scanned, 0 hits")
    return 0


if __name__ == '__main__':
    sys.exit(main())
