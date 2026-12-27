import json, urllib.request, datetime

REPOS = {
    "zvlzPlay": "https://cloudstream.zvlz.my.id/builds/repo.json",
    "IndoStream": "https://raw.githubusercontent.com/TeKuma25/IndoStream/builds/repo.json",
    "CXXX": "https://raw.githubusercontent.com/phisher98/CXXX/builds/CXXX.json",
}
# category -> ordered candidates (first healthy wins, rest are fallbacks)
CATEGORIES = {
    "film": ["Idlix", "Ngefilm", "LayarKaca", "Dutamovie"],
    "anime": ["Otakudesu", "Samehadaku", "Kuramanime", "Anoboy"],
    "dub": ["Dubbindo"],
    "live": ["IPTV", "IndoTV"],
    "jav": ["MissAV", "JAVPoint", "SuperJav"],
    "western": ["FullPorner", "AllPornStream"],
    "hentai": ["Hanime", "HentaiHaven", "Nekopoi"],
}
CURATED = sorted({name for names in CATEGORIES.values() for name in names})
# Source sites behind each provider, probed daily to catch broken scrapers
# that repository status alone misses.
SITES = {
    "Idlix": "https://idlix.asia",
    "Otakudesu": "https://otakudesu.cloud",
    "Samehadaku": "https://samehadaku.email",
    "Ngefilm": "https://ngefilm.site",
    "Dubbindo": "https://dubbindo.com",
    "MissAV": "https://missav.ws",
    "JAVPoint": "https://javpoint.com",
    "SuperJav": "https://supjav.com",
    "FullPorner": "https://fullporner.com",
    "Hanime": "https://hanime.tv",
    "Nekopoi": "https://nekopoi.care",
}

def probe(url):
    """ok / blocked (Cloudflare etc, inconclusive) / empty / down"""
    try:
        req = urllib.request.Request(url, headers={
            "User-Agent": "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"})
        with urllib.request.urlopen(req, timeout=20) as r:
            body = r.read(300_000).decode(errors="ignore").lower()
            if r.status != 200:
                return "blocked" if r.status in (403, 429, 503) else "down"
            links = body.count("<a ")
            if links < 20 or len(body) < 5000:
                return "empty"
            return "ok"
    except urllib.error.HTTPError as e:
        return "blocked" if e.code in (403, 429, 503) else "down"
    except Exception:
        return "down"

def fetch(url):
    req = urllib.request.Request(url, headers={"User-Agent": "ChipzStream-HealthCheck"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode())

providers = {}
errors = {}
for repo_name, repo_url in REPOS.items():
    try:
        repo = fetch(repo_url)
        for list_url in repo.get("pluginLists", []):
            for plugin in fetch(list_url):
                name = plugin.get("internalName")
                if name in CURATED and name not in providers:
                    providers[name] = {
                        "repository": repo_name,
                        "repositoryUrl": repo_url,
                        "status": plugin.get("status"),
                        "version": plugin.get("version"),
                    }
    except Exception as e:
        errors[repo_name] = str(e)

for name in CURATED:
    providers.setdefault(name, {"repository": None, "repositoryUrl": None,
                                "status": 0, "version": None})
    if name in SITES:
        providers[name]["site"] = SITES[name]
        providers[name]["probe"] = probe(SITES[name])

now = datetime.datetime.now(datetime.timezone.utc).isoformat()
health = {"checked_at": now, "providers": providers}
if errors:
    health["errors"] = errors
with open("provider-health.json", "w") as f:
    json.dump(health, f, indent=2, sort_keys=True)

# Remote config the app syncs: active = first healthy per category + fallbacks.
active, disabled = [], []
for category, candidates in CATEGORIES.items():
    def rank(c):
        p = providers[c]
        probe_ok = p.get("probe", "ok") == "ok"
        probe_blocked = p.get("probe") == "blocked"
        if p["status"] == 1 and probe_ok:
            return 0
        if p["status"] == 1 and probe_blocked:
            return 1
        if p["status"] == 1:
            return 2
        if p["status"] == 3:
            return 3
        return 4
    chosen = [c for c in sorted(candidates, key=rank) if rank(c) < 4][:2]
    for name in chosen:
        active.append({"name": name, "category": category,
                       "repositoryUrl": providers[name]["repositoryUrl"]})
    for name in candidates:
        if name not in chosen:
            disabled.append(name)

config = {"updated_at": now, "active": active, "disabled": disabled}
with open("chipz-providers.json", "w") as f:
    json.dump(config, f, indent=2, sort_keys=True)
print(json.dumps(config, indent=2, sort_keys=True))
