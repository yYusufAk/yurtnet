#!/usr/bin/env python3
"""Updates the KYK dorm menus in <dir> (default: menus), from two unofficial websites.

Usage: python scripts/fetch_menus.py [dir] [--cities ankara,samsun] [--skip-choices]

The two addresses are not kept in the repository. They come from the environment variables MENU_SOURCE_1 and
MENU_SOURCE_2 (repository secrets in GitHub Actions), or for a local run from scripts/sources.local (git-ignored),
one `NAME=https://host` per line.

- Source 1 has the whole month with all choices ("Düğün Çorba / Mahluta Çorba") on one page per city, for the cities
  in SOURCE_1_CITIES. A city is asked again on Mondays, or as soon as we are about to run out of days for it.
- Source 2 covers the other cities it has. Its archive page (one request per city and month) gives every published
  day with the first choice of each item; the other choices are on two pages per day, fetched for today and later
  only, a limited number per run. Such a day is marked "full" and never requested again.

Both are asked slowly. A 429 is waited out a few times, after that the run leaves the rest of that source for the
next run. A file is rewritten only when its days changed. A city that could not be read keeps its old file, and a
file with "manual": true (a menu contributed by hand) is never touched.
"""

import argparse
import datetime
import html
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path



def source(name: str) -> str:
    value = os.environ.get(name, "")
    local = Path(__file__).with_name("sources.local")
    if not value and local.exists():
        for line in local.read_text(encoding="utf-8").splitlines():
            key, _, rest = line.partition("=")
            if key.strip() == name:
                value = rest.strip()
    if not value.startswith("https://"):
        sys.exit(f"{name} is not set (environment or scripts/sources.local)")
    value = value.rstrip("/")
    if os.environ.get("GITHUB_ACTIONS"):
        print(f"::add-mask::{value}")
        print(f"::add-mask::{urllib.parse.urlsplit(value).hostname}")
    return value


FIRST = SECOND = ""  # set in main()
MONTHS = "ocak subat mart nisan mayis haziran temmuz agustos eylul ekim kasim aralik".split()
CITIES = set("""adana adiyaman afyonkarahisar agri aksaray amasya ankara antalya ardahan artvin aydin balikesir bartin
batman bayburt bilecik bingol bitlis bolu burdur bursa canakkale cankiri corum denizli diyarbakir duzce edirne elazig
erzincan erzurum eskisehir gaziantep giresun gumushane hakkari hatay igdir isparta istanbul izmir kahramanmaras karabuk
karaman kars kastamonu kayseri kilis kirikkale kirklareli kirsehir kocaeli konya kutahya malatya manisa mardin mersin
mugla mus nevsehir nigde ordu osmaniye rize sakarya samsun sanliurfa siirt sinop sivas sirnak tekirdag tokat trabzon
tunceli usak van yalova yozgat zonguldak""".split())
SOURCE_1_CITIES = set("""adana afyonkarahisar ankara antalya balikesir bolu burdur bursa canakkale denizli diyarbakir duzce
edirne erzincan erzurum eskisehir gaziantep isparta istanbul izmir kahramanmaras karabuk karaman kayseri kirklareli konya
kutahya malatya mersin mugla nevsehir nigde rize sakarya samsun siirt sivas tokat trabzon usak yozgat""".split())
MEALS = (("breakfast", "kahvalti", 0), ("dinner", "aksam", 1))
DELAY = 4
MAX_WAITS = 3
MAX_DAY_FETCHES = 60  # per run; each is two requests
waits_left = {}


class RateLimited(Exception):
    pass


def get(url: str) -> str:
    host = urllib.parse.urlsplit(url).hostname
    label = "source 1" if url.startswith(FIRST) else "source 2"
    while True:
        time.sleep(DELAY)
        request = urllib.request.Request(url, headers={"User-Agent": "YurtNet menu fetcher"})
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return response.read().decode("utf-8")
        except urllib.error.HTTPError as error:
            if error.code != 429:
                raise
            if waits_left.setdefault(host, MAX_WAITS) == 0:
                raise RateLimited(host) from None
            waits_left[host] -= 1
            asked = error.headers.get("Retry-After", "")
            seconds = min(int(asked), 900) if asked.isdigit() else 600
            print(f"  429 from {label}, waiting {seconds} s", flush=True)
            time.sleep(seconds)


def month_number(name: str) -> int:
    folded = name.replace("I", "ı").replace("İ", "i").lower().translate(str.maketrans("çğıöşü", "cgiosu"))
    return MONTHS.index(folded) + 1


def parse_net(page: str) -> dict:
    """{"2026-12": {"2026-12-16": {"breakfast": [...], "dinner": [...], "full": True}}} from a city page of source 1."""
    months = {}
    for section in re.split(r'<section class="kyk-day-box', page)[1:]:
        label = re.search(r'aria-label="(\d{1,2}) (\S+) (\d{4})', section)
        if not label:
            continue
        try:
            date = datetime.date(int(label.group(3)), month_number(label.group(2)), int(label.group(1)))
        except ValueError:
            continue
        day = {}
        for key, slug, _ in MEALS:
            found = re.search(rf'data-meal="{slug}".*?<ul class="kyk-dishes">(.*?)</ul>', section, flags=re.S)
            if not found:
                continue
            meal = []
            for li in re.findall(r"<li[^>]*>(.*?)</li>", found.group(1), flags=re.S):
                text = html.unescape(re.sub(r"<[^>]+>", "", li))
                # "A/B" is a choice, "1/4 Ekmek" is not.
                choices = [re.sub(r"\s+", " ", c).strip() for c in re.split(r"(?<!\d)\s*/\s*(?!\d)", text)]
                choices = [c for c in choices if c]
                if choices:
                    meal.append(choices[0] if len(choices) == 1 else choices)
            if meal:
                day[key] = meal
        if day:
            day["full"] = True
            months.setdefault(f"{date:%Y-%m}", {})[date.isoformat()] = day
    return months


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
    """Items of one meal from a day page of source 2; an item with several choices becomes a list."""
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
            day[key] = parse_meal(get(f"{SECOND}/{city}/{slug}?date={date}"), date, meal_type)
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


def is_manual(path: Path) -> bool:
    return path.exists() and json.loads(path.read_text(encoding="utf-8")).get("manual") is True


def write_month(root: Path, city: str, month: str, days: dict, today: datetime.date) -> None:
    path = root / month / f"{city}.json"
    if is_manual(path) or days == read_days(path):
        return
    menu = {
        "city": city,
        "month": month,
        "updated": today.isoformat(),
        "days": dict(sorted(days.items())),
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(menu, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    index_path = root / "index.json"
    index = json.loads(index_path.read_text(encoding="utf-8")) if index_path.exists() else {"cities": {}}
    index["cities"][city] = sorted(set(index["cities"].get(city, [])) | {month})
    index_path.write_text(json.dumps(index, sort_keys=True) + "\n", encoding="utf-8", newline="\n")


def needs_net(root: Path, city: str, today: datetime.date) -> bool:
    path = root / f"{today:%Y-%m}" / f"{city}.json"
    if today.weekday() == 0 or not path.exists():
        return True
    last = max(read_days(path), default="")
    return last < (today + datetime.timedelta(days=3)).isoformat()


def from_net(root: Path, cities: list, today: datetime.date) -> list:
    errors = []
    for number, city in enumerate(cities, 1):
        try:
            months = parse_net(get(f"{FIRST}/{city}/"))
        except (OSError, ValueError) as error:
            errors.append(f"{city}: {error}")
            print(f"[source 1: {number}/{len(cities)}] {city}: error ({error})", flush=True)
            continue
        if not months:
            errors.append(f"{city}: no days on the page")
        for month, found in months.items():
            write_month(root, city, month, {**read_days(root / month / f"{city}.json"), **found}, today)
        summary = "; ".join(f"{m}: {len(d)} days" for m, d in sorted(months.items())) or "nothing published"
        print(f"[source 1: {number}/{len(cities)}] {city}: {summary}", flush=True)
    return errors


def archives(root: Path, cities: list, today: datetime.date) -> list:
    errors = []
    for number, city in enumerate(cities, 1):
        parts = []
        for first, create in months_to_check(today):
            month = f"{first:%Y-%m}"
            path = root / month / f"{city}.json"
            if not path.exists() and not create:
                continue
            try:
                found = parse_archive(get(f"{SECOND}/{city}/arsiv/{MONTHS[first.month - 1]}-{first.year}"), month)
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
        print(f"[source 2: {number}/{len(cities)}] {city}: {'; '.join(parts) or 'nothing read'}", flush=True)
    return errors


def choices(root: Path, cities: list, today: datetime.date) -> None:
    todo = []
    for first, _ in months_to_check(today):
        month = f"{first:%Y-%m}"
        for city in cities:
            for date, day in read_days(root / month / f"{city}.json").items():
                if date >= today.isoformat() and not day.get("full"):
                    todo.append((date, city, month))
    todo.sort()
    print(f"days still without choices: {len(todo)}, fetching at most {MAX_DAY_FETCHES}", flush=True)
    failures = 0
    for date, city, month in todo[:MAX_DAY_FETCHES]:
        days = read_days(root / month / f"{city}.json")
        try:
            days[date] = full_day(city, date, days[date])
        except (OSError, ValueError) as error:
            failures += 1
            print(f"  {city} {date}: only first choices ({error})", flush=True)
            if failures >= 10:
                print("::warning::day pages keep failing; the site may have changed")
                return
            continue
        failures = 0
        write_month(root, city, month, days, today)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("dir", nargs="?", default="menus", type=Path)
    parser.add_argument("--cities", default="")
    parser.add_argument("--skip-choices", action="store_true", help="no day pages from source 2")
    args = parser.parse_args()

    global FIRST, SECOND
    FIRST, SECOND = source("MENU_SOURCE_1"), source("MENU_SOURCE_2")

    today = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=3))).date()
    wanted = {c.strip() for c in args.cities.split(",") if c.strip()} or CITIES
    failed = []

    net = sorted(c for c in SOURCE_1_CITIES & wanted if args.cities or needs_net(args.dir, c, today))
    print(f"source 1: {len(net)} cities to ask", flush=True)
    try:
        errors = from_net(args.dir, net, today)
        if net and len(errors) > len(net) // 2:
            failed.append("source 1: most cities failed:\n" + "\n".join(errors[:10]))
    except RateLimited:
        print("::warning::source 1 keeps answering 429; the rest comes with the next run")

    others = CITIES - SOURCE_1_CITIES
    if wanted & others:
        try:
            listed = set(re.findall(re.escape(urllib.parse.urlsplit(SECOND).hostname) + r"/([a-z]+)/arsiv/", get(SECOND + "/sitemap.xml"))) & others & wanted
            month = f"{today:%Y-%m}"
            # Fewest days first: if the site cuts us off, the next run continues with the rest.
            cities = sorted(listed, key=lambda c: (len(read_days(args.dir / month / f"{c}.json")), c))
            behind = [c for c in cities if args.cities or today.weekday() == 0
                      or max(read_days(args.dir / month / f"{c}.json"), default="") < (today + datetime.timedelta(days=3)).isoformat()]
            archives(args.dir, behind, today)
            if not args.skip_choices:
                choices(args.dir, cities, today)
        except RateLimited:
            print("::warning::source 2 keeps answering 429; the rest comes with the next run")
        except OSError as error:
            failed.append(f"source 2: {error}")

    if failed:
        sys.exit("\n".join(failed))


if __name__ == "__main__":
    main()
