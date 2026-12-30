#!/usr/bin/env python3
"""A small stand-in for a Jellyfin server, for tests on this machine only.

  python3 tools/mock_jellyfin.py [port=8097]     emulator address: http://10.0.2.2:8097

Any user name works with the password "demo"; "wrong" is refused. Quick Connect approves itself on
the third poll. All titles, artwork and media are made up and generated here with Pillow and ffmpeg.
POST /mock/expire makes every later call answer 401. GET /mock/log lists the requests received.
"""
import hashlib, io, json, pathlib, re, subprocess, sys, threading, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from PIL import Image, ImageDraw

HERE = pathlib.Path(__file__).resolve().parent
MEDIA = HERE / "fixtures/media"; MEDIA.mkdir(parents=True, exist_ok=True)
T = 10_000_000  # ticks per second
LOG, EXPIRED, POLLS = [], [False], {}
LOCK = threading.Lock()

def ffmpeg(name, *args):
    out = MEDIA / name
    if not out.exists():
        tmp = out.with_name("tmp-" + name)
        subprocess.run(["ffmpeg", "-v", "error", "-y", *args, str(tmp)], check=True); tmp.rename(out)
    return out

SRT = "\n".join(f"{i}\n00:00:{i*4:02d},000 --> 00:00:{i*4+3:02d},000\n%s {i}\n" for i in range(1, 14))

def build_media():
    for l, w in (("eng", "English line"), ("por", "Legenda em português")): (MEDIA / f"{l}.srt").write_text(SRT % ((w,) * 13), encoding="utf-8")
    ffmpeg("video.mkv", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=24:duration=60", "-f", "lavfi", "-i", "sine=440:duration=60",
           "-f", "lavfi", "-i", "sine=880:duration=60", "-i", str(MEDIA / "eng.srt"), "-i", str(MEDIA / "por.srt"),
           "-map", "0", "-map", "1", "-map", "2", "-map", "3", "-map", "4", "-c:v", "libx264", "-preset", "ultrafast", "-g", "48", "-pix_fmt", "yuv420p",
           "-c:a", "aac", "-c:s", "srt", "-metadata:s:a:0", "language=eng", "-metadata:s:a:1", "language=por", "-metadata:s:s:0", "language=eng", "-metadata:s:s:1", "language=por")
    if not (MEDIA / "hls.m3u8").exists():
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", str(MEDIA / "video.mkv"), "-map", "0:v", "-map", "0:a:0", "-vf", "scale=640:-2", "-c:v", "libx264", "-preset", "ultrafast",
                        "-g", "48", "-c:a", "aac", "-hls_time", "4", "-hls_playlist_type", "vod", "-hls_segment_filename", str(MEDIA / "seg%03d.ts"), str(MEDIA / "hls.m3u8")], check=True)
    for i in range(1, 4): ffmpeg(f"song{i}.mp3", "-f", "lavfi", "-i", f"sine={220*i}:duration=40", "-b:a", "128k")

STREAMS = [
    dict(Index=0, Type="Video", Codec="h264", Width=1280, Height=720, BitRate=2000000, VideoRangeType="SDR", DisplayTitle="720p H264 SDR", IsDefault=True),
    dict(Index=1, Type="Audio", Codec="aac", Language="eng", Channels=1, DisplayTitle="English - AAC - Mono", IsDefault=True),
    dict(Index=2, Type="Audio", Codec="aac", Language="por", Channels=1, DisplayTitle="Portuguese - AAC - Mono"),
    dict(Index=3, Type="Subtitle", Codec="subrip", Language="eng", DisplayTitle="English - SUBRIP", IsTextSubtitleStream=True),
    dict(Index=4, Type="Subtitle", Codec="subrip", Language="por", DisplayTitle="Portuguese - SUBRIP", IsTextSubtitleStream=True),
]
ITEMS = {}
def add(id, type, name, **k):
    it = dict(Id=id, Type=type, Name=name, ImageTags={"Primary": "p"}, UserData=dict(PlaybackPositionTicks=0, Played=False, IsFavorite=False), **k)
    if type in ("Movie", "Episode"):
        it["RunTimeTicks"] = 60 * T
        it["MediaSources"] = [dict(Id=id, Name=name, Container="mkv", Bitrate=2000000, RunTimeTicks=60 * T, MediaStreams=STREAMS, DefaultAudioStreamIndex=1)]
        it["Chapters"] = [dict(Name=n, StartPositionTicks=s * T) for n, s in (("Opening", 0), ("Middle", 20), ("Ending", 45))]
    if type != "Episode": it["BackdropImageTags"] = ["b"]
    ITEMS[id] = it; return it

PEOPLE = [dict(Id="p1", Name="Mara Voss", Role="Captain", Type="Actor"), dict(Id="p2", Name="Elias North", Role="Engineer", Type="Actor"), dict(Id="p3", Name="Iris Chen", Type="Director")]
def build_items():
    for i, n, c in (("lib-movies", "Movies", "movies"), ("lib-shows", "Shows", "tvshows"), ("lib-music", "Music", "music"), ("lib-sets", "Collections", "boxsets")):
        add(i, "CollectionFolder", n, CollectionType=c)
    names = ["The Long Orbit", "Harbor Lights", "Glass Horizon", "Second Sunrise", "The Distant Lantern", "Redwood Sky", "Arctic Signal", "Paper Moons"]
    names += [f"Made-up Movie {i}" for i in range(9, 131)]
    for i, n in enumerate(names):
        add(f"m{i}", "Movie", n, ParentId="lib-movies", ProductionYear=2026 - i % 30, OfficialRating="PG-13", CommunityRating=round(9 - i * 0.04, 1), Genres=["Science Fiction", "Drama"] if i % 2 else ["Adventure"],
            Overview="A research crew follows a signal past the mapped edge of the solar system, where each transmission challenges what they believed. " * 2, Taglines=["Some signals should stay distant."], People=PEOPLE, Studios=[dict(Name="Northlight Pictures")])
    ITEMS["m0"]["UserData"].update(PlaybackPositionTicks=15 * T, PlayedPercentage=25)
    ITEMS["m2"]["UserData"]["Played"] = True
    for s, n in enumerate(["Atlas Station", "Signal House", "Tide"]):
        add(f"s{s}", "Series", n, ParentId="lib-shows", ProductionYear=2025, Overview="Engineers keep an impossible station alive, one repair at a time.", Genres=["Drama"], People=PEOPLE, ChildCount=2, OfficialRating="TV-14", CommunityRating=8.1)
        for z in (1, 2):
            add(f"s{s}z{z}", "Season", f"Season {z}", SeriesId=f"s{s}", SeriesName=n, IndexNumber=z, ParentId=f"s{s}", ChildCount=6, SeriesPrimaryImageTag="p")
            for e in range(1, 7):
                add(f"s{s}z{z}e{e}", "Episode", f"Episode Title {e}", SeriesId=f"s{s}", SeriesName=n, SeasonId=f"s{s}z{z}", SeasonName=f"Season {z}", IndexNumber=e, ParentIndexNumber=z,
                    ParentId=f"s{s}z{z}", SeriesPrimaryImageTag="p", ParentBackdropItemId=f"s{s}", ParentBackdropImageTags=["b"], Overview="Forty hours without sleep, and the radios stay silent.")
    ITEMS["s0z1e1"]["UserData"]["Played"] = True
    ITEMS["s0z1e3"]["UserData"].update(PlaybackPositionTicks=30 * T, PlayedPercentage=50)
    add("set0", "BoxSet", "Orbit Collection", ParentId="lib-sets", ChildCount=3)
    for a in range(4):
        add(f"ar{a}", "MusicArtist", f"Artist {a+1}", Overview="Invented musicians.")
        for b in range(2):
            al = f"al{a}{b}"
            add(al, "MusicAlbum", f"Album {a+1}.{b+1}", ParentId="lib-music", AlbumArtist=f"Artist {a+1}", AlbumArtists=[dict(Id=f"ar{a}", Name=f"Artist {a+1}")], ProductionYear=2020 + b, ChildCount=3)
            for t in range(1, 4):
                add(f"{al}t{t}", "Audio", f"Song {t}", Album=f"Album {a+1}.{b+1}", AlbumId=al, AlbumPrimaryImageTag="p", AlbumArtist=f"Artist {a+1}", Artists=[f"Artist {a+1}"], IndexNumber=t, ParentIndexNumber=1, ParentId=al, RunTimeTicks=40 * T,
                    MediaSources=[dict(Id=f"{al}t{t}", Container="mp3", Bitrate=128000, MediaStreams=[dict(Index=0, Type="Audio", Codec="mp3", Channels=1)])])
    add("pl0", "Playlist", "Evening Mix", ParentId="lib-music", ChildCount=4, MediaType="Audio")

def picture(id, kind, width):
    h = hashlib.md5((ITEMS.get(id, {}).get("SeriesId") or id).encode()).digest()
    type = ITEMS.get(id, {}).get("Type", "Person")
    ratio = 9 / 16 if kind != "Primary" or type == "Episode" else 1 if type in ("Audio", "MusicAlbum", "MusicArtist", "Playlist", "Person") else 1.5
    w = min(max(width, 60), 1280); hgt = int(w * ratio)
    im = Image.new("RGB", (1, 2)); im.putpixel((0, 0), tuple(40 + x // 2 for x in h[:3])); im.putpixel((0, 1), tuple(x // 3 for x in h[3:6]))
    im = im.resize((w, hgt), Image.BILINEAR); d = ImageDraw.Draw(im); r = w * (0.16 + h[6] / 1500); cx, cy = w * (0.3 + h[7] / 640), hgt * (0.3 + h[8] / 800)
    d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=tuple(120 + x // 2 for x in h[9:12]))
    b = io.BytesIO(); im.save(b, "JPEG", quality=85); return b.getvalue()

class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def do_GET(self): self.go()
    do_POST = do_DELETE = do_HEAD = do_GET

    def js(self, o, code=200): self.raw(json.dumps(o).encode(), "application/json", code)
    def raw(self, b, ct, code=200, extra=()):
        self.send_response(code); self.send_header("Content-Type", ct); self.send_header("Content-Length", str(len(b)))
        for k, v in extra: self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD": self.wfile.write(b)
    def file(self, p, ct):
        data = p.read_bytes(); m = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        if not m: return self.raw(data, ct, extra=[("Accept-Ranges", "bytes")])
        a = int(m[1]); z = min(int(m[2] or len(data) - 1), len(data) - 1)
        if a >= len(data): return self.raw(b"", ct, 416)
        self.raw(data[a:z + 1], ct, 206, [("Accept-Ranges", "bytes"), ("Content-Range", f"bytes {a}-{z}/{len(data)}")])
    def page(self, items, q):
        s, n = int(q.get("startindex", 0)), int(q.get("limit", 0) or 0)
        self.js(dict(Items=items[s:s + n] if n else items[s:], TotalRecordCount=len(items), StartIndex=s))

    def go(self):
        u = urllib.parse.urlsplit(self.path); path = u.path.strip("/"); q = {k.lower(): v for k, v in urllib.parse.parse_qsl(u.query)}
        n = int(self.headers.get("Content-Length") or 0); raw = self.rfile.read(n) if n else b""
        try: body = json.loads(raw) if raw else {}
        except ValueError: body = {}
        if not path.startswith(("mock", "Items/")) or self.command != "GET" or "PlaybackInfo" in path:
            with LOCK: LOG.append(dict(method=self.command, path=path, query=q, body={k: v for k, v in body.items() if k not in ("Pw", "DeviceProfile")} if isinstance(body, dict) else None))
        try: self.route(path, q, body)
        except (BrokenPipeError, ConnectionResetError): pass

    def route(self, p, q, body):
        if p == "mock/expire": EXPIRED[0] = True; return self.js({})
        if p == "mock/reset": EXPIRED[0] = False; LOG.clear(); return self.js({})
        if p == "mock/log": return self.js(LOG)
        if p == "System/Info/Public": return self.js(dict(Id="mock", ServerName="Cinelume Test Server", Version="10.11.0", ProductName="Jellyfin Server"))
        if p == "Users/AuthenticateByName":
            if body.get("Pw") != "demo": return self.js({}, 401)
            EXPIRED[0] = False; return self.js(dict(User=dict(Id="u1", Name=body.get("Username", "demo")), AccessToken="mock-token", ServerId="mock"))
        if p == "QuickConnect/Enabled": return self.js(True)
        if p == "QuickConnect/Initiate": POLLS["qc"] = 0; return self.js(dict(Secret="qc", Code="123456", Authenticated=False))
        if p == "QuickConnect/Connect": POLLS["qc"] = POLLS.get("qc", 0) + 1; return self.js(dict(Secret="qc", Code="123456", Authenticated=POLLS["qc"] >= 3))
        if p == "Users/AuthenticateWithQuickConnect": EXPIRED[0] = False; return self.js(dict(User=dict(Id="u1", Name="demo"), AccessToken="mock-token", ServerId="mock"))
        m = re.fullmatch(r"Items/([^/]+)/Images/(\w+)(/\d+)?", p)
        if m: return self.raw(picture(m[1], m[2], int(q.get("fillwidth", 400))), "image/jpeg")
        if "mock-token" not in self.headers.get("Authorization", "") and q.get("api_key") != "mock-token" and q.get("apikey") != "mock-token": return self.js({}, 401)
        if EXPIRED[0]: return self.js({}, 401)
        I = ITEMS; every = list(I.values())
        if p == "UserViews": return self.page([i for i in every if i["Type"] == "CollectionFolder"], q)
        if p == "UserItems/Resume": return self.page([i for i in every if i["UserData"]["PlaybackPositionTicks"] and not i["UserData"]["Played"]], q)
        if p == "Shows/NextUp":
            out = []
            for s in ([q["seriesid"]] if q.get("seriesid") else ["s0", "s1", "s2"]):
                nx = next((e for e in every if e["Type"] == "Episode" and e["SeriesId"] == s and not e["UserData"]["Played"]), None)
                if nx: out.append(nx)
            return self.page(out, q)
        if p == "Items/Latest":
            kind = {"lib-movies": "Movie", "lib-shows": "Series", "lib-music": "MusicAlbum"}.get(q.get("parentid"))
            return self.js([i for i in every if i["Type"] == kind][3:3 + int(q.get("limit", 20))] or [i for i in every if i["Type"] == kind])
        if p == "Items": return self.query(q)
        if p == "Genres": return self.page([dict(Id="g" + g, Name=g, Type="Genre") for g in ("Adventure", "Drama", "Science Fiction")], q)
        if p == "Artists/AlbumArtists": return self.page([i for i in every if i["Type"] == "MusicArtist"], q)
        if p == "Playlists/pl0/Items": return self.page([dict(I[k], PlaylistItemId="e" + k) for k in ("al00t1", "al10t2", "al20t3", "al30t1")], q)
        m = re.fullmatch(r"Shows/([^/]+)/(Seasons|Episodes)", p)
        if m: return self.page([i for i in every if i["Type"] == m[2][:-1] and i["SeriesId"] == m[1] and q.get("seasonid") in (None, i.get("SeasonId"))], q)
        m = re.fullmatch(r"Items/([^/]+)/Similar", p)
        if m: return self.page([i for i in every if i["Type"] == I[m[1]]["Type"] and i["Id"] != m[1]][:8], q)
        m = re.fullmatch(r"Items/([^/]+)/PlaybackInfo", p)
        if m:
            it = I.get(m[1])
            if not it: return self.js({}, 404)
            src = dict(it["MediaSources"][0]); limit = body.get("MaxStreamingBitrate") or q.get("maxstreamingbitrate"); direct = (not limit or int(limit) >= 2000000) and body.get("EnableDirectPlay", True)
            burn = body.get("AlwaysBurnInSubtitleWhenTranscoding")
            src.update(SupportsDirectPlay=direct, SupportsDirectStream=direct, SupportsTranscoding=True)
            src["MediaStreams"] = [dict(s, DeliveryMethod="External", DeliveryUrl=f"/Videos/{m[1]}/{m[1]}/Subtitles/{s['Index']}/0/Stream.srt") if s["Type"] == "Subtitle" and not burn else s for s in src["MediaStreams"]]
            if not direct: src["TranscodingUrl"] = f"/videos/{m[1]}/master.m3u8?PlaySessionId=ps1&api_key=mock-token"
            return self.js(dict(MediaSources=[src], PlaySessionId="ps1"))
        m = re.fullmatch(r"Items/([^/]+)/Download", p)
        if m: return self.file(MEDIA / self.media(m[1]), "application/octet-stream")
        m = re.fullmatch(r"Items/([^/]+)", p)
        if m: return self.js(I[m[1]]) if m[1] in I else self.js({}, 404)
        m = re.fullmatch(r"User(Played|Favorite)Items/([^/]+)", p)
        if m:
            on = self.command == "POST"; ud = I[m[2]]["UserData"]
            if m[1] == "Played":
                for i in every:
                    if m[2] in (i["Id"], i.get("SeriesId"), i.get("SeasonId")): i["UserData"].update(Played=on, PlaybackPositionTicks=0)
            else: ud["IsFavorite"] = on
            return self.js(ud)
        m = re.fullmatch(r"MediaSegments/([^/]+)", p)
        if m: return self.js(dict(Items=[dict(Type="Intro", StartTicks=5 * T, EndTicks=12 * T), dict(Type="Outro", StartTicks=52 * T, EndTicks=60 * T)] if I.get(m[1], {}).get("Type") == "Episode" else []))
        m = re.fullmatch(r"(?i)Videos/([^/]+)/stream(\.\w+)?", p)
        if m: return self.file(MEDIA / "video.mkv", "video/x-matroska")
        m = re.fullmatch(r"(?i)Videos/[^/]+/(master\.m3u8|seg\d+\.ts)", p)
        if m: return self.file(MEDIA / ("hls.m3u8" if m[1].endswith("m3u8") else m[1]), "application/vnd.apple.mpegurl" if m[1].endswith("m3u8") else "video/mp2t")
        m = re.search(r"/Subtitles/(\d+)/", p)
        if m: return self.file(MEDIA / ("eng.srt" if m[1] == "3" else "por.srt"), "application/x-subrip")
        m = re.fullmatch(r"Audio/([^/]+)/(stream(\.\w+)?|universal)", p)
        if m: return self.file(MEDIA / self.media(m[1]), "audio/mpeg")
        m = re.fullmatch(r"Audio/([^/]+)/Lyrics", p)
        if m: return self.js(dict(Lyrics=[dict(Text=f"Made-up line {i}", Start=i * 4 * T) for i in range(9)])) if m[1].endswith("t1") else self.js({}, 404)
        if p in ("Sessions/Playing/Progress", "Sessions/Playing/Stopped") and body.get("ItemId") in I:
            I[body["ItemId"]]["UserData"]["PlaybackPositionTicks"] = body.get("PositionTicks") or 0
        if p.startswith(("Sessions/", "Videos/ActiveEncodings")): return self.raw(b"", "text/plain", 204)
        self.js({}, 404)

    def media(self, id): return f"song{id[-1]}.mp3" if ITEMS[id]["Type"] == "Audio" else "video.mkv"

    def query(self, q):
        out = [i for i in ITEMS.values() if i["Type"] != "CollectionFolder"]
        types = set(filter(None, q.get("includeitemtypes", "").split(",")))
        if types: out = [i for i in out if i["Type"] in types]
        par = q.get("parentid")
        if par == "set0": out = [ITEMS[k] for k in ("m0", "m1", "m2")]
        elif par and not (par == "lib-music" and types): out = [i for i in out if i.get("ParentId") == par]
        if q.get("ids"): out = [i for i in out if i["Id"] in q["ids"].split(",")]
        for key in ("albumartistids", "artistids"):
            if q.get(key): out = [i for i in out if any(a["Id"] == q[key] for a in i.get("AlbumArtists", [])) or i.get("AlbumArtist") == ITEMS.get(q[key], {}).get("Name")]
        if q.get("personids"): out = [i for i in out if any(a["Id"] == q["personids"] for a in i.get("People", []))]
        if q.get("genres"): out = [i for i in out if set(q["genres"].split("|")) & set(i.get("Genres", []))]
        if q.get("searchterm"): out = [i for i in out if q["searchterm"].lower() in i["Name"].lower()]
        if q.get("namestartswith"): out = [i for i in out if i["Name"].lower().startswith(q["namestartswith"].lower())]
        f = q.get("filters", "")
        if q.get("isplayed") or "IsUnplayed" in f or "IsPlayed" in f:
            want = q.get("isplayed", "").lower() == "true" or "IsPlayed" in f; out = [i for i in out if i["UserData"]["Played"] == want]
        if q.get("isfavorite", "").lower() == "true" or "IsFavorite" in f: out = [i for i in out if i["UserData"]["IsFavorite"]]
        by = q.get("sortby", "").split(",")[0]
        key = {"SortName": lambda i: i["Name"].lower(), "ProductionYear": lambda i: i.get("ProductionYear", 0), "PremiereDate": lambda i: i.get("ProductionYear", 0), "CommunityRating": lambda i: i.get("CommunityRating", 0)}.get(by)
        if key: out.sort(key=key)
        if "Descending" in q.get("sortorder", ""): out.reverse()
        self.page(out, q)

if __name__ == "__main__":
    build_media(); build_items(); port = int(sys.argv[1]) if len(sys.argv) > 1 else 8097
    print(f"ready on {port}: {len(ITEMS)} items", flush=True); ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()
