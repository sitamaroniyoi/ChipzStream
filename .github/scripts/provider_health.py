import json, urllib.request, datetime

REPOS = {
    "zvlzPlay": "https://cloudstream.zvlz.my.id/builds/repo.json",
    "IndoStream": "https://raw.githubusercontent.com/TeKuma25/IndoStream/builds/repo.json",
    "CXXX": "https://raw.githubusercontent.com/phisher98/CXXX/builds/CXXX.json",
}
CURATED = ["Idlix", "Otakudesu", "Samehadaku", "Ngefilm", "Dubbindo", "IPTV",
           "IndoTV", "MissAV", "SuperJav", "FullPorner", "Hanime", "Nekopoi"]

def fetch(url):
    req = urllib.request.Request(url, headers={"User-Agent": "ChipzStream-HealthCheck"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode())

result = {"checked_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
          "providers": {}}
for repo_name, repo_url in REPOS.items():
    try:
        repo = fetch(repo_url)
        for list_url in repo.get("pluginLists", []):
            for plugin in fetch(list_url):
                name = plugin.get("internalName")
                if name in CURATED and name not in result["providers"]:
                    result["providers"][name] = {
                        "repository": repo_name,
                        "status": plugin.get("status"),
                        "version": plugin.get("version"),
                    }
    except Exception as e:
        result.setdefault("errors", {})[repo_name] = str(e)

for name in CURATED:
    result["providers"].setdefault(name, {"repository": None, "status": 0, "version": None})

with open("provider-health.json", "w") as f:
    json.dump(result, f, indent=2, sort_keys=True)
print(json.dumps(result, indent=2, sort_keys=True))
