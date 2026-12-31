"""Asks Parallel's free search the way the app does (work/Mcp.kt) and prints everything as packed lines."""
import base64, gzip, json, sys, time, urllib.request
URL = "https://mcp.parallel.ai/mcp"; session = None
def send(method, params, number=1):
    global session
    head = {"Content-Type": "application/json", "Accept": "application/json, text/event-stream", "User-Agent": "SemaChorus-Android"}
    if session: head["Mcp-Session-Id"] = session
    body = {"jsonrpc": "2.0", "method": method}
    if number is not None: body["id"] = number
    if params is not None: body["params"] = params
    r = urllib.request.urlopen(urllib.request.Request(URL, json.dumps(body).encode(), head), timeout=60)
    if method == "initialize": session = r.headers.get("Mcp-Session-Id")
    text = r.read().decode()
    if text.lstrip().startswith("{"): return json.loads(text)
    got = [json.loads(l[5:]) for l in text.splitlines() if l.startswith("data:")]
    return got[-1] if got else None
send("initialize", {"protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "SemaChorus", "version": "1"}}); send("notifications/initialized", None, None)
out = []
for ask in json.load(open(sys.argv[1])):
    start = time.time()
    try:
        r = send("tools/call", {"name": "web_search", "arguments": {"objective": ask["objective"], "search_queries": ask["queries"]}}); text = "\n".join(c.get("text", "") for c in r["result"]["content"])
        found = json.loads(text).get("results", [])
    except Exception as e: found = []; print("FAILED", ask["id"], str(e)[:200])
    out.append({**ask, "ms": int((time.time() - start) * 1000), "found": [{"t": f.get("title") or "", "a": f.get("url") or "", "d": f.get("publish_date") or "", "x": "\n".join(f.get("excerpts") or [])} for f in found]})
    print(ask["id"], out[-1]["ms"], "ms", len(found), "pages", sum(len(f["x"]) for f in out[-1]["found"]), "letters", flush=True); time.sleep(1)
packed = base64.b64encode(gzip.compress(json.dumps(out).encode())).decode()
for i in range(0, len(packed), 3000): print("KEPT", packed[i:i + 3000])
