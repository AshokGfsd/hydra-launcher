import base64, pathlib, re, urllib.request, urllib.parse
root = pathlib.Path("app/src/main/assets")
url = "https://fonts.googleapis.com/css2?family=Sora:wght@300;400;500;600&family=JetBrains+Mono:wght@400;500&display=swap"
agent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": agent})
    with urllib.request.urlopen(req, timeout=30) as response:
        return response.read(12_000_000)
css = get(url).decode("utf-8")
assert "Sora" in css and "JetBrains Mono" in css
cache = {}
def embed(match):
    u = match.group(1).strip("'\"")
    parsed = urllib.parse.urlparse(u)
    if parsed.scheme != "https" or parsed.hostname != "fonts.gstatic.com":
        raise ValueError("Unexpected font source")
    if u not in cache:
        data = get(u)
        if data[:4] != b"wOF2": raise ValueError("Expected WOFF2 font")
        cache[u] = base64.b64encode(data).decode("ascii")
    return "url(data:font/woff2;base64," + cache[u] + ")"
css = re.sub(r"url\(([^)]+)\)", embed, css)
assert cache
(root / "aura-fonts.css").write_text(css, encoding="utf-8")
licenses = root / "font-licenses"
licenses.mkdir(exist_ok=True)
for font in ("sora", "jetbrainsmono"):
    license_data = get("https://raw.githubusercontent.com/google/fonts/main/ofl/"+font+"/OFL.txt")
    assert b"SIL OPEN FONT LICENSE" in license_data
    (licenses / (font+"-OFL.txt")).write_bytes(license_data)
print("Packaged original font families and license notices:", len(cache), "font subsets")
