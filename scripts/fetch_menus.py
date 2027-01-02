#!/usr/bin/env python3
"""Updates the KYK dorm menus in <dir> (default: menus) from an unofficial website.

Usage: python scripts/fetch_menus.py [dir] [--cities ankara,samsun]

The address is not kept in the repository. It comes from the environment variable MENU_SOURCE (a repository secret in
GitHub Actions), or for a local run from scripts/sources.local (git-ignored), as `MENU_SOURCE=https://host`.

Each province has two pages, breakfast and dinner, with every published day of this month and the last one and all
choices of an item ("Düğün Çorba / Mahluta Çorba"). The site answers 429 after about ten requests, and that ends the
run: the workflow runs about three times a day, checked.json remembers when each province was last read, and no
province is read twice a day. Each comes around in about three days, sooner when its stored menu is about to end.
listed.json keeps which provinces the site has, as linked from its own pages.

A source has once started to send made-up menus. Days that are over do not change, so when most of the stored past
days of a province are different on the page, nothing of that page is kept and the run ends with an error.

A file is rewritten only when its days changed. A province that could not be read keeps its old file, and a file with
"manual": true (a menu contributed by hand) is never touched.
"""

import argparse
import datetime
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

CITIES = set("""adana adiyaman afyonkarahisar agri aksaray amasya ankara antalya ardahan artvin aydin balikesir bartin
batman bayburt bilecik bingol bitlis bolu burdur bursa canakkale cankiri corum denizli diyarbakir duzce edirne elazig
erzincan erzurum eskisehir gaziantep giresun gumushane hakkari hatay igdir isparta istanbul izmir kahramanmaras karabuk
karaman kars kastamonu kayseri kilis kirikkale kirklareli kirsehir kocaeli konya kutahya malatya manisa mardin mersin
mugla mus nevsehir nigde ordu osmaniye rize sakarya samsun sanliurfa siirt sinop sivas sirnak tekirdag tokat trabzon
tunceli usak van yalova yozgat zonguldak""".split())
MEALS = (("breakfast", "kahvalti", 0), ("dinner", "aksam", 1))
DELAY = float(os.environ.get("MENU_DELAY") or 4)  # seconds between two requests
MIN_PAST_MEALS = 4  # fewer stored past meals than this say nothing about a page


class RateLimited(Exception):
    pass


def read_source() -> str:
    value = os.environ.get("MENU_SOURCE", "")
    local = Path(__file__).with_name("sources.local")
    if not value and local.exists():
        for line in local.read_text(encoding="utf-8").splitlines():
            key, _, rest = line.partition("=")
            if key.strip() == "MENU_SOURCE":
                value = rest.strip()
    if not value.startswith("https://"):
        sys.exit("MENU_SOURCE is not set (environment or scripts/sources.local)")
    value = value.rstrip("/")
    if os.environ.get("GITHUB_ACTIONS"):
        print(f"::add-mask::{value}")
        print(f"::add-mask::{urllib.parse.urlsplit(value).hostname}")
    return value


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


def parse_page(page: str, city: str, meal_type: int) -> dict:
    """{"2027-01-02": ["Omlet", ["Zeytinli", "Peynirli Açma"]]} from a page; ValueError if it is not that page."""
    chunks = re.findall(r'self\.__next_f\.push\(\[1,("(?:[^"\\]|\\.)*")\]\)', page, flags=re.S)
    data = "".join(json.loads(chunk) for chunk in chunks)
    if f'"initialCitySlug":"{city}","initialMealType":{meal_type},' not in data:
        raise ValueError("not the page that was asked for")
    start = data.index('"initialMenus":') + len('"initialMenus":')
    days = {}
    for menu in json.JSONDecoder().raw_decode(data[start:])[0]:
        date = str(menu.get("date", ""))[:10]
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", date) or menu.get("mealType") != meal_type:
            continue
        items = []
        for key in ("first", "second", "third", "fourth"):
            choices = [re.sub(r"\s+", " ", c).strip() for c in (menu.get(key) or "").split(" / ")]
            choices = [c for c in choices if c]
            if choices:
                items.append(choices[0] if len(choices) == 1 else choices)
        if items:
            days[date] = items
    return days


def linked_cities(page: str) -> set:
    return set(re.findall(r'href="/([a-z]+)/(?:aksam|kahvalti)"', page)) & CITIES


def first_choices(items: list) -> list:
    """A meal in a form where spelling details and the other choices do not count as a change."""
    return [re.sub(r"\W", "", (i[0] if isinstance(i, list) else i).lower()) for i in items]


def looks_made_up(stored: dict, found: dict, today: datetime.date) -> bool:
    """True when most meals of the days that are over differ from what was stored."""
    pairs = [
        (stored[date][key], day[key])
        for date, day in found.items()
        if date < today.isoformat() and date in stored
        for key, _, _ in MEALS
        if key in day and key in stored[date]
    ]
    same = sum(first_choices(a) == first_choices(b) for a, b in pairs)
    return len(pairs) >= MIN_PAST_MEALS and same * 2 < len(pairs)


def read_json(path: Path, default):
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else default


def write_json(path: Path, data) -> None:
    path.write_text(json.dumps(data, indent=1, sort_keys=True) + "\n", encoding="utf-8", newline="\n")


def write_month(root: Path, city: str, month: str, days: dict, today: datetime.date) -> None:
    path = root / month / f"{city}.json"
    old = read_json(path, {})
    if old.get("manual") is True or days == old.get("days"):
        return
    menu = {"city": city, "month": month, "updated": today.isoformat(), "days": dict(sorted(days.items()))}
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(menu, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    index_path = root / "index.json"
    index = read_json(index_path, {"cities": {}})
    index["cities"][city] = sorted(set(index["cities"].get(city, [])) | {month})
    index_path.write_text(json.dumps(index, sort_keys=True) + "\n", encoding="utf-8", newline="\n")


def due(root: Path, city: str, checked: dict, today: datetime.date) -> tuple:
    """Sort key: a province is due three days after its last reading, or the next day if its menu ends by tomorrow."""
    last = max((max(read_json(p, {}).get("days") or [""]) for p in root.glob(f"????-??/{city}.json")), default="")
    read = datetime.date.fromisoformat(checked.get(city, "2000-01-01"))
    ends_soon = last <= (today + datetime.timedelta(days=1)).isoformat()
    return read + datetime.timedelta(days=1 if ends_soon else 3), last, city


def update_city(root: Path, source: str, city: str, today: datetime.date) -> str:
    """Reads both pages of [city] and stores this month and the next; returns a line for the log."""
    found = {}
    for key, slug, meal_type in MEALS:
        page = get(f"{source}/{city}/{slug}")
        for date, items in parse_page(page, city, meal_type).items():
            found.setdefault(date, {})[key] = items
        linked = linked_cities(page)
        if linked:
            write_json(root / "listed.json", sorted(linked | {city}))
    months = sorted({date[:7] for date in found})
    files = {m: read_json(root / m / f"{city}.json", {}) for m in months}
    stored = {date: day for f in files.values() if not f.get("manual") for date, day in f.get("days", {}).items()}
    if looks_made_up(stored, found, today):
        raise ValueError("the days that are over have changed, so this is not the real menu; nothing kept")
    parts = []
    for month in months:
        if month < f"{today:%Y-%m}":
            continue
        days = dict(files[month].get("days", {}))
        for date, day in found.items():
            if date.startswith(month):
                days[date] = {**days.get(date, {}), **day}
        write_month(root, city, month, days, today)
        parts.append(f"{month}: {len(days)} days")
    return ", ".join(parts) or "nothing published"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("dir", nargs="?", default="menus", type=Path)
    parser.add_argument("--cities", default="")
    args = parser.parse_args()

    source = read_source()
    today = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=3))).date()
    checked = read_json(args.dir / "checked.json", {})
    wanted = {c.strip() for c in args.cities.split(",") if c.strip()} & CITIES
    cities = sorted(
        wanted or {c for c in read_json(args.dir / "listed.json", sorted(CITIES)) if checked.get(c, "") < today.isoformat()},
        key=lambda c: due(args.dir, c, checked, today),
    )
    print(f"{len(cities)} provinces to read", flush=True)
    failed = []
    for number, city in enumerate(cities, 1):
        try:
            result = update_city(args.dir, source, city, today)
        except RateLimited:
            print("the site answers 429/403; the rest comes with the next run", flush=True)
            break
        except (OSError, ValueError) as error:
            result = f"error ({error})"
            failed.append(f"{city}: {error}")
        checked[city] = today.isoformat()  # also after an error, so that one bad page does not hold up the rest
        write_json(args.dir / "checked.json", checked)
        print(f"[{number}/{len(cities)}] {city}: {result}", flush=True)
        if len(failed) >= 3:
            failed.append("stopped after three errors")
            break
    if failed:
        sys.exit("\n".join(failed))


if __name__ == "__main__":
    main()
