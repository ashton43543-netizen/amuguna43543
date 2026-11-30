#!/usr/bin/env python3
"""경제 뉴스 RSS를 모아 news.json으로 저장합니다. (표준 라이브러리만 사용)

사용: python3 scripts/fetch_news.py [출력경로]
GitHub Actions에서 매일 실행되어 앱이 이 파일을 읽어 랜덤 기사를 보여줍니다.
"""
import html
import json
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timedelta, timezone
from email.utils import parsedate_to_datetime

FEEDS = [
    ("한국경제", "https://www.hankyung.com/feed/economy"),
    ("한국경제", "https://www.hankyung.com/feed/finance"),
    ("매일경제", "https://www.mk.co.kr/rss/30100041/"),
    ("연합뉴스", "https://www.yna.co.kr/rss/economy.xml"),
    ("머니투데이", "https://rss.mt.co.kr/mt_news.xml"),
    ("경향신문", "https://www.khan.co.kr/rss/rssdata/economy_news.xml"),
    ("Google 뉴스", "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=ko&gl=KR&ceid=KR:ko"),
]

MAX_AGE_HOURS = 48
MAX_ITEMS = 80
KST = timezone(timedelta(hours=9))
UA = "Mozilla/5.0 (compatible; haru-econ-news/1.0)"

# 경제와 무관해 보이는 기사 제외용
SKIP = re.compile(r"(포토|\[사진\]|부고|인사\]|\[인사|운세|날씨|별세|모집|이벤트|광고)")


def clean(text, limit=None):
    text = html.unescape(re.sub(r"<[^>]+>", " ", text or ""))
    text = re.sub(r"\s+", " ", text).strip()
    if limit and len(text) > limit:
        text = text[: limit - 1].rstrip() + "…"
    return text


def parse_date(s):
    if not s:
        return None
    try:
        d = parsedate_to_datetime(s)
    except (TypeError, ValueError):
        try:
            d = datetime.fromisoformat(s.strip().replace("Z", "+00:00"))
        except ValueError:
            return None
    if d.tzinfo is None:
        d = d.replace(tzinfo=KST)
    return d


def local(el, name):
    """네임스페이스와 무관하게 자식 요소 텍스트 찾기."""
    for c in el:
        if c.tag.split("}")[-1] == name:
            return (c.text or "").strip() or c.attrib.get("href", "")
    return ""


def parse_feed(source, xml_bytes):
    root = ET.fromstring(xml_bytes)
    items = [e for e in root.iter() if e.tag.split("}")[-1] in ("item", "entry")]
    out = []
    for it in items:
        title = clean(local(it, "title"))
        link = local(it, "link").strip()
        if not title or not link.startswith("http"):
            continue
        src = source
        # Google 뉴스는 "제목 - 언론사" 형식
        if source == "Google 뉴스":
            gsrc = local(it, "source")
            m = re.match(r"^(.*) - ([^-]+)$", title)
            if m:
                title, src = m.group(1).strip(), m.group(2).strip()
            if gsrc:
                src = gsrc
        desc = clean(local(it, "description") or local(it, "summary"), 180)
        if source == "Google 뉴스":
            desc = ""  # 구글 뉴스 설명은 제목 반복이라 제외
        out.append({
            "title": title,
            "url": link,
            "source": src,
            "summary": desc,
            "published": parse_date(local(it, "pubDate") or local(it, "published") or local(it, "updated") or local(it, "date")),
        })
    return out


def fetch(url):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/rss+xml, application/xml, text/xml, */*"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return r.read()


def build(feed_results):
    now = datetime.now(timezone.utc)
    seen, items = set(), []
    for item in sorted((i for res in feed_results for i in res), key=lambda i: i["published"] or now, reverse=True):
        key = re.sub(r"\W+", "", item["title"])[:40]
        if key in seen or SKIP.search(item["title"]):
            continue
        if item["published"] and now - item["published"] > timedelta(hours=MAX_AGE_HOURS):
            continue
        seen.add(key)
        items.append({
            "title": item["title"],
            "url": item["url"],
            "source": item["source"],
            "summary": item["summary"],
            "published": item["published"].astimezone(KST).isoformat(timespec="minutes") if item["published"] else "",
        })
        if len(items) >= MAX_ITEMS:
            break
    return {"updatedAt": now.astimezone(KST).isoformat(timespec="minutes"), "count": len(items), "items": items}


def main():
    out_path = sys.argv[1] if len(sys.argv) > 1 else "news.json"
    results = []
    for source, url in FEEDS:
        try:
            parsed = parse_feed(source, fetch(url))
            print(f"OK   {len(parsed):3d}  {source}  {url}")
            results.append(parsed)
        except Exception as e:  # 한 곳이 실패해도 나머지로 계속
            print(f"FAIL      {source}  {url}  ({e})")
    data = build(results)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    print(f"총 {data['count']}개 기사 → {out_path}")
    if data["count"] == 0:
        sys.exit("기사를 하나도 가져오지 못했습니다.")


if __name__ == "__main__":
    main()
