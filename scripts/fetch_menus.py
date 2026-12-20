#!/usr/bin/env python3
"""Updates the KYK dorm menus in <dir> (default: menus), from two unofficial websites.

Usage: python scripts/fetch_menus.py [dir] [--cities ankara,samsun]

The two addresses are not kept in the repository. They come from the environment variables MENU_SOURCE_1 and
MENU_SOURCE_2 (repository secrets in GitHub Actions), or for a local run from scripts/sources.local (git-ignored),
one `NAME=https://host` per line.

- Source 2 is the one we trust. Its archive page (one request per city and month) gives every published day with
  the first choice of each item. A city is read again and again, because the site corrects days shortly before them.
  A stored day that still has the same first choices is kept; any other is replaced. The site refuses robots on its
  day pages, the only place there with the other choices ("Düğün Çorba / Mahluta Çorba"), so they are not asked.
- Source 1 has the whole month with all choices on one page per city, for the cities in ALT_CITIES, but its menus
  are often wrong. It is only used for the other choices: a day of source 2 whose first choices are the same on
  source 1 takes the day from source 1.

Source 2 answers 429 or 403 after a dozen or two requests and waiting half an hour does not help, so a 429 ends the run.
The workflow runs several times a day; checked.json remembers when each city was last read, and a run takes the
ones not read for the longest time and none twice a day. listed.json keeps which city has which month on source 2
(from its sitemap, read once a day), so that no request goes to a month that is not published.
A file is rewritten only when its days changed. A city that could not be read keeps its old file, and a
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
ALT_CITIES = set("""ankara antalya balikesir bolu burdur bursa canakkale denizli diyarbakir duzce
edirne erzincan erzurum eskisehir gaziantep isparta istanbul izmir kahramanmaras karabuk karaman kayseri kirklareli konya
kutahya malatya mersin mugla nevsehir nigde rize sakarya siirt sivas tokat trabzon usak yozgat""".split())
MEALS = (("breakfast", "kahvalti"), ("dinner", "aksam"))
DELAY = float(os.environ.get("MENU_DELAY") or 4)  # seconds between two requests


class RateLimited(Exception):
    pass


def get(url: str, delay: float = DELAY) -> str:
    time.sleep(delay)
    request = urllib.request.Request(url, headers={"User-Agent": "YurtNet menu fetcher"})
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return response.read().decode("utf-8")
    except urllib.error.HTTPError as error:
        if error.code in (403, 429):  # both mean "enough for now": asking on would only make it worse
            raise RateLimited from None
        raise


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
        for key, slug in MEALS:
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
        for (key, _), ul in zip(MEALS, lists):
            items = re.findall(r"<li[^>]*>(.*?)</li>", ul, flags=re.S)
            items = [html.unescape(re.sub(r"<[^>]+>", "", i)).strip() for i in items]
            items = [i for i in items if i]
            if items:
                day[key] = items
        if day:
            days[date] = day
    return days


def first_choices(day: dict) -> dict:
    """The day as the archive page shows it, in a form where spelling details do not count as a change."""
    return {
        key: [re.sub(r"\W", "", (item[0] if isinstance(item, list) else item).lower()) for item in day.get(key, [])]
        for key, _ in MEALS
    }


def merge_archive(days: dict, found: dict, today: datetime.date) -> dict:
    """Stored days updated from an archive page: a day whose menu changed is replaced, the rest stay as they are.
    A coming day the page does not have is dropped: it can only be from source 1, which is often wrong."""
    days = {date: day for date, day in days.items() if date in found or date < today.isoformat()}
    changed = {
        date: day
        for date, day in found.items()
        if first_choices(day) != first_choices(days.get(date, {})) or (day.get("full") and day != days.get(date))
    }
    return {**days, **changed}


def listed_months(page: str, host: str) -> dict:
    """{"samsun": ["2026-12", ...]} from the sitemap of source 2."""
    months = {}
    for city, name, year in re.findall(re.escape(host) + r"/([a-z]+)/arsiv/([a-z]+)-(\d{4})", page):
        if city in CITIES and name in MONTHS:
            months.setdefault(city, set()).add(f"{year}-{MONTHS.index(name) + 1:02d}")
    return {city: sorted(found) for city, found in sorted(months.items())}


def read_listed(root: Path, today: datetime.date) -> dict:
    """The cached listing, or the sitemap again when the cache is not from today."""
    path = root / "listed.json"
    cached = json.loads(path.read_text(encoding="utf-8")) if path.exists() else {}
    if cached.get("read") == today.isoformat():
        return cached["months"]
    months = listed_months(get(SECOND + "/sitemap.xml"), urllib.parse.urlsplit(SECOND).hostname)
    if not months:
        raise ValueError("the sitemap lists no city")
    data = {"read": today.isoformat(), "months": months}
    path.write_text(json.dumps(data, indent=1) + "\n", encoding="utf-8", newline="\n")
    return months


def months_to_read(listed: list, today: datetime.date) -> list:
    """This month and the next, as far as they are published."""
    this = f"{today:%Y-%m}"
    following = f"{(today.replace(day=1) + datetime.timedelta(days=32)):%Y-%m}"
    return [m for m in (this, following) if m in listed]


def read_checked(root: Path) -> dict:
    path = root / "checked.json"
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else {}


def mark_checked(root: Path, city: str, today: datetime.date) -> None:
    checked = {**read_checked(root), city: today.isoformat()}
    (root / "checked.json").write_text(json.dumps(checked, indent=1, sort_keys=True) + "\n", encoding="utf-8", newline="\n")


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


def alternatives(city: str) -> dict:
    """{"2026-12-16": day} from source 1, or nothing if the city is not there or the page cannot be read."""
    if city not in ALT_CITIES:
        return {}
    try:
        months = parse_net(get(f"{FIRST}/{city}/", delay=1))
    except (OSError, ValueError, RateLimited):
        return {}
    return {date: day for found in months.values() for date, day in found.items()}


def with_alternatives(found: dict, other: dict) -> dict:
    """The days of source 2, each taken from source 1 when its first choices are the same there."""
    return {
        date: other[date] if date in other and first_choices(other[date]) == first_choices(day) else day
        for date, day in found.items()
    }


def archives(root: Path, cities: list, listed: dict, today: datetime.date) -> None:
    for number, city in enumerate(cities, 1):
        parts = []
        failed = False
        other = None
        for month in months_to_read(listed.get(city, []), today):
            year, number_of_month = map(int, month.split("-"))
            try:
                found = parse_archive(get(f"{SECOND}/{city}/arsiv/{MONTHS[number_of_month - 1]}-{year}"), month)
            except (OSError, ValueError) as error:
                if getattr(error, "code", None) != 404:
                    failed = True
                    parts.append(f"{month}: error ({error})")
                continue
            if found:
                if other is None:
                    other = alternatives(city)
                found = with_alternatives(found, other)
                days = merge_archive(read_days(root / month / f"{city}.json"), found, today)
                write_month(root, city, month, days, today)
                choices = sum(1 for d in found.values() if d.get("full"))
                parts.append(f"{month}: {len(days)} days, {choices} with all choices")
        if not failed:
            mark_checked(root, city, today)
        print(f"[source 2: {number}/{len(cities)}] {city}: {'; '.join(parts) or 'nothing published'}", flush=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("dir", nargs="?", default="menus", type=Path)
    parser.add_argument("--cities", default="")
    args = parser.parse_args()

    global FIRST, SECOND
    FIRST, SECOND = source("MENU_SOURCE_1"), source("MENU_SOURCE_2")

    today = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=3))).date()
    wanted = {c.strip() for c in args.cities.split(",") if c.strip()} or CITIES
    failed = []

    checked = read_checked(args.dir)
    try:
        listed = read_listed(args.dir, today)
        cities = sorted(
            (c for c in set(listed) & wanted if args.cities or checked.get(c, "") < today.isoformat()),
            key=lambda c: (checked.get(c, ""), c),
        )
        print(f"source 2: {len(cities)} of {len(listed)} cities not read today", flush=True)
        archives(args.dir, cities, listed, today)
    except RateLimited:
        print("source 2 answers 429/403; the rest comes with the next run", flush=True)
    except (OSError, ValueError) as error:
        failed.append(f"source 2: {error}")

    if failed:
        sys.exit("\n".join(failed))


if __name__ == "__main__":
    main()
