#!/usr/bin/env python3
"""Updates the KYK dorm menus in <dir> (default: menus) from kykyurtmenu.com, for every city the site has.

Usage: python scripts/fetch_menus.py [dir] [--cities ankara,samsun]

Two passes. First, for each city, the archive page of the current and the next month (and of the previous month
if we already have a file for it): one request per city and month, gives every published day with the first choice
of each item. Then the day pages, which have all choices ("Düğün Çorba / Mahluta Çorba"), only for today and later,
nearest day first; a day fetched this way is marked "full" and never requested again.

The site rate-limits: requests are {DELAY} s apart, a 429 is waited out a few times and after that the run stops
and leaves the rest for the next one. A file is rewritten only when its days changed.
"""

import argparse
import datetime
import html
import json
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

SITE = "https://kykyurtmenu.com"
MONTHS = "ocak subat mart nisan mayis haziran temmuz agustos eylul ekim kasim aralik".split()
CITIES = set("""adana adiyaman afyonkarahisar agri aksaray amasya ankara antalya ardahan artvin aydin balikesir bartin
batman bayburt bilecik bingol bitlis bolu burdur bursa canakkale cankiri corum denizli diyarbakir duzce edirne elazig
erzincan erzurum eskisehir gaziantep giresun gumushane hakkari hatay igdir isparta istanbul izmir kahramanmaras karabuk
karaman kars kastamonu kayseri kilis kirikkale kirklareli kirsehir kocaeli konya kutahya malatya manisa mardin mersin
mugla mus nevsehir nigde ordu osmaniye rize sakarya samsun sanliurfa siirt sinop sivas sirnak tekirdag tokat trabzon
tunceli usak van yalova yozgat zonguldak""".split())
DELAY = 4
MAX_WAITS = 3
waits_left = MAX_WAITS


class RateLimited(Exception):
    pass


MEALS = (("breakfast", "kahvalti", 0), ("dinner", "aksam", 1))


def get(url: str) -> str:
    global waits_left
    while True:
        time.sleep(DELAY)
        request = urllib.request.Request(url, headers={"User-Agent": "YurtNet menu fetcher"})
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return response.read().decode("utf-8")
        except urllib.error.HTTPError as error:
            if error.code != 429:
                raise
            if waits_left == 0:
                raise RateLimited() from None
            waits_left -= 1
            asked = error.headers.get("Retry-After", "")
            seconds = min(int(asked), 900) if asked.isdigit() else 600
            print(f"  429 from the site, waiting {seconds} s", flush=True)
            time.sleep(seconds)


def parse_archive(page: str, month: str) -> dict:
    days = {}
    # Each day is a card that starts with its "?date=" link and holds two lists: breakfast, then dinner.
    parts = re.split(r'href="/[a-z]+\?date=(\d{4}-\d{2}-\d{2})"', page)
    for date, body in zip(parts[1::2], parts[2::2]):
        lists = re.findall(r"<ul[^>]*>(.*?)</ul>", body, flags=re.S)
        if len(lists) < 2 or not date.startswith(month + "-") or date in days:
            continue
        day = {}
        for (key, _, _), ul in zip(MEALS, lists):
            items = re.findall(r"<li[^>]*>(.*?)</li>", ul, flags=re.S)
            items = [html.unescape(re.sub(r"<[^>]+>", "", i)).strip() for i in items]
            items = [i for i in items if i]
            if items:
                day[key] = items
        if day:
            days[date] = day
    return days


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


def full_day(city: str, date: str, archived: dict) -> dict:
    day = {}
    for key, slug, meal_type in MEALS:
        if key in archived:
            day[key] = parse_meal(get(f"{SITE}/{city}/{slug}?date={date}"), date, meal_type)
    day["full"] = True
    return day


def months_to_check(today: datetime.date) -> list:
    first = today.replace(day=1)
    previous = (first - datetime.timedelta(days=1)).replace(day=1)
    months = [(previous, False), (first, True)]
    if today.day >= 20:  # next month is not published earlier; asking would waste the rate limit
        months.append(((first + datetime.timedelta(days=32)).replace(day=1), True))
    return months


def read_days(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))["days"] if path.exists() else {}


def write_month(root: Path, city: str, month: str, days: dict, today: datetime.date) -> None:
    path = root / month / f"{city}.json"
    if days == read_days(path):
        return
    menu = {
        "city": city,
        "month": month,
        "source": "kykyurtmenu.com",
        "updated": today.isoformat(),
        "days": dict(sorted(days.items())),
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(menu, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    index_path = root / "index.json"
    index = json.loads(index_path.read_text(encoding="utf-8")) if index_path.exists() else {"cities": {}}
    index["cities"][city] = sorted(set(index["cities"].get(city, [])) | {month})
    index_path.write_text(json.dumps(index, sort_keys=True) + "\n", encoding="utf-8", newline="\n")


def archives(root: Path, cities: list, today: datetime.date) -> list:
    """First pass. Returns the errors."""
    errors = []
    for number, city in enumerate(cities, 1):
        parts = []
        for first, create in months_to_check(today):
            month = f"{first:%Y-%m}"
            path = root / month / f"{city}.json"
            if not path.exists() and not create:
                continue
            try:
                found = parse_archive(get(f"{SITE}/{city}/arsiv/{MONTHS[first.month - 1]}-{first.year}"), month)
            except urllib.error.HTTPError as error:
                if error.code != 404:
                    errors.append(f"{city} {month}: {error}")
                continue
            except (OSError, ValueError) as error:
                errors.append(f"{city} {month}: {error}")
                continue
            if not found:
                continue
            days = read_days(path)
            for date, day in found.items():
                if not days.get(date, {}).get("full"):
                    days[date] = day
            write_month(root, city, month, days, today)
            parts.append(f"{month}: {len(days)} days")
        print(f"[{number}/{len(cities)}] {city}: {'; '.join(parts) or 'nothing published'}", flush=True)
    return errors


def choices(root: Path, cities: list, today: datetime.date) -> None:
    """Second pass: day pages for today and later."""
    todo = []
    for first, _ in months_to_check(today):
        month = f"{first:%Y-%m}"
        for city in cities:
            for date, day in read_days(root / month / f"{city}.json").items():
                if date >= today.isoformat() and not day.get("full"):
                    todo.append((date, city, month))
    todo.sort()
    print(f"day pages to fetch: {len(todo)} days", flush=True)
    failures = 0
    for done, (date, city, month) in enumerate(todo, 1):
        days = read_days(root / month / f"{city}.json")
        try:
            days[date] = full_day(city, date, days[date])
        except (OSError, ValueError) as error:
            failures += 1
            print(f"  {city} {date}: only first choices ({error})", flush=True)
            if failures >= 10:
                sys.exit("day pages kept failing: the site has probably changed")
            continue
        failures = 0
        write_month(root, city, month, days, today)
        if done % 50 == 0:
            print(f"  {done}/{len(todo)}", flush=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("dir", nargs="?", default="menus", type=Path)
    parser.add_argument("--cities", default="")
    args = parser.parse_args()

    today = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=3))).date()
    try:
        listed = set(re.findall(r"kykyurtmenu\.com/([a-z]+)/arsiv/", get(SITE + "/sitemap.xml"))) & CITIES
        if args.cities:
            listed &= {c.strip() for c in args.cities.split(",")}
        if not listed:
            sys.exit("no cities to fetch (sitemap changed, or --cities matches nothing)")
        # Cities with the fewest days this month first: if the site cuts us off, the next run continues with the rest.
        month = f"{today:%Y-%m}"
        cities = sorted(listed, key=lambda c: (len(read_days(args.dir / month / f"{c}.json")), c))
        errors = archives(args.dir, cities, today)
        if len(errors) > len(cities) // 2:
            sys.exit("most requests failed:\n" + "\n".join(errors[:10]))
        choices(args.dir, cities, today)
    except RateLimited:
        print("::warning::the site keeps answering 429; stopping here, the rest comes with the next run")


if __name__ == "__main__":
    main()
