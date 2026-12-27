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
    "jav": ["MissAV", "SuperJav"],
    "western": ["FullPorner", "AllPornStream"],
    "hentai": ["Hanime", "HentaiHaven", "Nekopoi"],
}
CURATED = sorted({name for names in CATEGORIES.values() for name in names})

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

now = datetime.datetime.now(datetime.timezone.utc).isoformat()
health = {"checked_at": now, "providers": providers}
if errors:
    health["errors"] = errors
with open("provider-health.json", "w") as f:
    json.dump(health, f, indent=2, sort_keys=True)

# Remote config the app syncs: active = first healthy per category + fallbacks.
active, disabled = [], []
for category, candidates in CATEGORIES.items():
    healthy = [c for c in candidates if providers[c]["status"] == 1]
    slow = [c for c in candidates if providers[c]["status"] == 3]
    chosen = (healthy + slow)[:2]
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
