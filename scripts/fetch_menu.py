#!/usr/bin/env python3
"""Downloads one month of a city's KYK menu from kykyurtmenu.com and writes it in the app's format.

Usage: python scripts/fetch_menu.py samsun 2026-12 menus app/src/main/assets/menus

Writes <dir>/<yyyy-MM>/<city>.json and adds the month to <dir>/index.json, for every <dir> given.
The month's archive page says which days are published, but shows only the first choice of each item.
The choices ("Düğün Çorba / Mahluta Çorba") are on the day pages, so every published day that is not
already marked "full" in the output file costs two more requests, a second apart. A day whose pages
cannot be read keeps its archive version and is tried again on the next run. The site's robots.txt
asks crawlers to stay off `?date=` pages: keep the runs small and infrequent (weekly), and ask the
site owner before distributing the app.

The site publishes a month in parts, so run this again later. Nothing is written when no day could be
read or a day has an empty meal.
"""

import calendar
import datetime
import html
import json
import re
import sys
import time
import urllib.request
from pathlib import Path

MONTHS = "ocak subat mart nisan mayis haziran temmuz agustos eylul ekim kasim aralik".split()


def parse(page: str, month: str) -> dict:
    days = {}
    # Each day is a card that starts with its "?date=" link (read, never requested) and holds two lists.
    parts = re.split(r'href="/[a-z]+\?date=(\d{4}-\d{2}-\d{2})"', page)
    for date, body in zip(parts[1::2], parts[2::2]):
        lists = re.findall(r"<ul[^>]*>(.*?)</ul>", body, flags=re.S)
        if len(lists) < 2 or not date.startswith(month + "-") or date in days:
            continue
        meals = []
        for ul in lists[:2]:
            items = re.findall(r"<li[^>]*>(.*?)</li>", ul, flags=re.S)
            items = [html.unescape(re.sub(r"<[^>]+>", "", i)).strip() for i in items]
            meals.append([i for i in items if i])
        days[date] = {"breakfast": meals[0], "dinner": meals[1]}
    return days


def get(url: str) -> str:
    request = urllib.request.Request(url, headers={"User-Agent": "YurtNet menu fetcher"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return response.read().decode("utf-8")


def parse_meal(page: str, date: str, meal_type: int) -> list:
    """Items of one meal from a day page; an item with several choices becomes a list."""
    match = re.search(r'\\"item\\":(\{.*?\})', page)
    if not match:
        raise ValueError("no menu item in the page")
    item = json.loads(json.loads('"' + match.group(1) + '"'))
    if item.get("date") != date or item.get("mealType") != meal_type:
        raise ValueError(f"page is for {item.get('date')} / meal {item.get('mealType')}")
    meal = []
    for key in ("first", "second", "third", "fourth", "fifth", "sixth"):
        choices = [c.strip() for c in re.split(r"\s+/\s+", item.get(key) or "") if c.strip()]
        if choices:
            meal.append(choices[0] if len(choices) == 1 else choices)
    if not meal:
        raise ValueError("menu item is empty")
    return meal


def full_day(city: str, date: str) -> dict:
    day = {}
    for key, slug, meal_type in (("breakfast", "kahvalti", 0), ("dinner", "aksam", 1)):
        time.sleep(1)
        day[key] = parse_meal(get(f"https://kykyurtmenu.com/{city}/{slug}?date={date}"), date, meal_type)
    day["full"] = True
    return day


def main() -> None:
    if len(sys.argv) < 4 or not re.fullmatch(r"[a-z]+", sys.argv[1]) or not re.fullmatch(r"\d{4}-\d{2}", sys.argv[2]):
        sys.exit(__doc__)
    city, month, out_dirs = sys.argv[1], sys.argv[2], [Path(p) for p in sys.argv[3:]]
    year, number = int(month[:4]), int(month[5:])
    url = f"https://kykyurtmenu.com/{city}/arsiv/{MONTHS[number - 1]}-{year}"
    days = parse(get(url), month)
    expected = {f"{month}-{d:02d}" for d in range(1, calendar.monthrange(year, number)[1] + 1)}
    missing = sorted(expected - days.keys())
    empty = sorted(d for d, m in days.items() if not m["breakfast"] or not m["dinner"])
    if not days or empty:
        sys.exit(f"{url}: nothing written. days read: {len(days)}; days with an empty meal: {empty}")

    known = {}
    for root in out_dirs:
        path = root / month / f"{city}.json"
        if path.exists():
            saved = json.loads(path.read_text(encoding="utf-8"))["days"]
            known.update({d: m for d, m in saved.items() if m.get("full")})
    for date in sorted(days):
        if date in known:
            days[date] = known[date]
            continue
        try:
            days[date] = full_day(city, date)
        except (OSError, ValueError) as error:
            print(f"{date}: only first choices ({error})", file=sys.stderr)

    for root in out_dirs:
        path = root / month / f"{city}.json"
        old = json.loads(path.read_text(encoding="utf-8"))["days"] if path.exists() else {}
        menu = {
            "city": city,
            "month": month,
            "source": "kykyurtmenu.com",
            "updated": datetime.date.today().isoformat(),
            "days": dict(sorted({**old, **days}.items())),
        }
        text = json.dumps(menu, ensure_ascii=False, indent=1) + "\n"
        (root / month).mkdir(parents=True, exist_ok=True)
        (root / month / f"{city}.json").write_text(text, encoding="utf-8", newline="\n")
        index_path = root / "index.json"
        index = json.loads(index_path.read_text(encoding="utf-8")) if index_path.exists() else {"cities": {}}
        index["cities"][city] = sorted(set(index["cities"].get(city, [])) | {month})
        index_path.write_text(json.dumps(index, sort_keys=True) + "\n", encoding="utf-8", newline="\n")
    note = f", not published yet: {missing[0]} .. {missing[-1]}" if missing else ""
    print(f"{city} {month}: {len(days)} days{note} -> {', '.join(map(str, out_dirs))}")


if __name__ == "__main__":
    main()
