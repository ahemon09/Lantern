#!/usr/bin/env python3
"""Builds app/src/main/assets/archive.json from a fixed list of public domain films on the Internet Archive."""
import json
import re
import urllib.parse
import urllib.request

# (title, release year). Either released before 1931 or widely documented as public domain in the US.
SECTIONS = {
    "Silent classics": [
        ("The General", 1926), ("Sherlock Jr.", 1924), ("Nosferatu", 1922), ("The Kid", 1921),
        ("The Gold Rush", 1925), ("Safety Last!", 1923), ("The Phantom of the Opera", 1925),
        ("The Cabinet of Dr. Caligari", 1920), ("Nanook of the North", 1922),
    ],
    "Public domain features": [
        ("Night of the Living Dead", 1968), ("His Girl Friday", 1940), ("Charade", 1963),
        ("House on Haunted Hill", 1959), ("Carnival of Souls", 1962), ("D.O.A.", 1950),
    ],
}
COLLECTIONS = "feature_films OR silent_films OR SciFi_Horror OR Film_Noir OR Comedy_Films"


def get(url):
    request = urllib.request.Request(url, headers={"User-Agent": "Lantern-build"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def norm(text):
    return re.sub(r"[^a-z0-9]", "", str(text).lower())


def find(title, year):
    query = 'title:("%s") AND mediatype:movies AND collection:(%s)' % (title, COLLECTIONS)
    url = "https://archive.org/advancedsearch.php?" + urllib.parse.urlencode(
        [("q", query), ("fl[]", "identifier"), ("fl[]", "title"), ("sort[]", "downloads desc"),
         ("rows", 15), ("output", "json")])
    for doc in get(url)["response"]["docs"]:
        # Exact title, optionally followed by the year, so remakes and compilations are skipped.
        if norm(doc.get("title")) not in (norm(title), norm(title) + str(year)):
            continue
        identifier = doc["identifier"]
        files = get("https://archive.org/metadata/" + identifier).get("files", [])
        videos = [f for f in files if f["name"].lower().endswith(".mp4")
                  and 50e6 < float(f.get("size", 0)) < 2e9]
        if not videos:
            continue
        best = max(videos, key=lambda f: float(f["size"]))
        return {
            "id": identifier,
            "title": title,
            "description": "%d. Public domain film from the Internet Archive." % year,
            "poster": "https://archive.org/services/img/" + identifier,
            "url": "https://archive.org/download/%s/%s" % (identifier, urllib.parse.quote(best["name"])),
        }
    return None


def main():
    sections = []
    for name, films in SECTIONS.items():
        items = []
        for title, year in films:
            try:
                item = find(title, year)
            except Exception as error:  # one unreachable film must not break the build
                item = None
                print("error", title, error)
            print("ok" if item else "missing", title, item["id"] if item else "")
            if item:
                items.append(item)
        if items:
            sections.append({"name": name, "items": items})
    with open("app/src/main/assets/archive.json", "w") as out:
        json.dump({"sections": sections}, out, indent=1)


if __name__ == "__main__":
    main()
