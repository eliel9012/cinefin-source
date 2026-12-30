#!/usr/bin/env python3
"""The fake server with the invented, translated catalog of the store screenshots.

  python3 tools/store_catalog.py ART_DIR [port=8098]     ART_DIR comes from store_art.swift

Titles and summaries are read from the Apple app's fixture (DebugUIFixtureCatalog.swift), so both stores show
the same made-up movies. GET /mock/lang/pt switches the language of a running server (en de es fr it pt).
"""
import ast, io, pathlib, re, sys
from http.server import ThreadingHTTPServer
from PIL import Image
import mock_jellyfin as mock

ART = pathlib.Path(sys.argv[1]); T = mock.T; ORDER = ["en", "de", "es", "fr", "it", "pt"]
SRC = (mock.HERE.parents[1] / "Labstream/Shared/Debug/DebugUIFixtureCatalog.swift").read_text()
STR = r'"(?:[^"\\]|\\.)*"'
LIST = r"\[\s*(?:" + STR + r",?\s*)+\]"
arr = lambda s: ast.literal_eval(s)
GENRES = {m[1]: arr(m[2]) for m in re.finditer(r"case \.(\w+): Tag\(tag: t\((" + LIST + r")\)\)", SRC)}

def specs(kind):
    out = []
    for b in re.split(kind + r"\(slug: ", SRC)[1:]:
        f = lambda name: (lambda m: arr(m[1]) if m else None)(re.search(name + r": (" + LIST + ")", b))
        num = lambda name: float(re.search(name + r": ([\d.]+)", b)[1])
        who = re.search(r"(?:director|creator): " + "(" + STR + ")", b)
        out.append(dict(slug=ast.literal_eval(re.match(STR, b)[0]), title=f("title"), tagline=f("tagline") if "tagline: nil" not in b.split("summary")[0] else None, summary=f("summary"), cast=f("cast"),
                        who=ast.literal_eval(who[1]), year=int(num("year")), rating=num("rating"), age=ast.literal_eval(re.search(r"contentRating: (" + STR + ")", b)[1]),
                        minutes=int(num("minutes")) if kind == "MovieSpec" else 45, genres=re.findall(r"\.(\w+)", re.search(r"genres: \[(.*?)\]", b)[1])))
    return out

MOVIES, SHOWS = specs("MovieSpec"), specs("ShowSpec")
EPS = [(arr(m[1]), arr(m[2])) for m in re.finditer(r"\((" + LIST + r"),\s*(" + LIST + r")\)", SRC.split("atlasSeasonOne:")[1])]
W = dict(movies=["Movies", "Filme", "Películas", "Films", "Film", "Filmes"], shows=["Shows", "Serien", "Series", "Séries", "Serie", "Séries"], music=["Music", "Musik", "Música", "Musique", "Musica", "Música"],
         season=["Season", "Staffel", "Temporada", "Saison", "Stagione", "Temporada"], episode=["Episode", "Folge", "Episodio", "Épisode", "Episodio", "Episódio"])
ALBUMS = [  # invented artists; title, artist, art, tracks
    (["Slow Light", "Langsames Licht", "Luz lenta", "Lumière lente", "Luce lenta", "Luz Lenta"], "Iris Vale", "sunrise"),
    (["Paper Moons", "Papiermonde", "Lunas de papel", "Lunes de papier", "Lune di carta", "Luas de Papel"], "Northlight Ensemble", "moons"),
    (["Harbor Hours", "Hafenstunden", "Horas de puerto", "Heures du port", "Ore di porto", "Horas do Porto"], "June Okafor", "harbor"),
    (["Aurora Lines", "Polarlinien", "Líneas de aurora", "Lignes d'aurore", "Linee d'aurora", "Linhas de Aurora"], "Erik Sand", "arctic"),
    (["Deep Water", "Tiefes Wasser", "Aguas profundas", "Eaux profondes", "Acque profonde", "Águas Profundas"], "Lena Holt", "quiet"),
    (["Old Forest", "Alter Wald", "Bosque antiguo", "Vieille forêt", "Vecchia foresta", "Floresta Antiga"], "Milo Grant", "redwood"),
]
TRACKS = EPS

def build(lang):
    n = ORDER.index(lang); t = lambda v: v[n]; I = mock.ITEMS; I.clear(); add = mock.add
    for k, c in (("movies", "movies"), ("shows", "tvshows"), ("music", "music")): add("lib-" + k, "CollectionFolder", t(W[k]), CollectionType=c)
    streams = [dict(Index=0, Type="Video", Codec="hevc", Width=3840, Height=2160, BitRate=24000000, VideoRangeType="HDR10", IsDefault=True), dict(Index=1, Type="Audio", Codec="eac3", Language="eng", Channels=6, IsDefault=True)]
    def media(it, minutes):
        it["RunTimeTicks"] = minutes * 60 * T; it["Chapters"] = []
        it["MediaSources"] = [dict(it["MediaSources"][0], Bitrate=24000000, RunTimeTicks=minutes * 60 * T, MediaStreams=streams)]
    def about(s): return dict(ProductionYear=s["year"], CommunityRating=s["rating"], OfficialRating=s["age"], Genres=[GENRES[g][n] for g in s["genres"]], Overview=t(s["summary"]), Taglines=[t(s["tagline"])] if s["tagline"] else [],
                              Studios=[dict(Name="Northlight Pictures")], People=[dict(Id="p-" + c, Name=c, Type="Actor") for c in s["cast"]] + [dict(Id="p-" + s["who"], Name=s["who"], Type="Director")])
    for s in sorted(MOVIES, key=lambda s: ["sunrise", "lantern", "redwood", "arctic", "moons", "quiet", "north"].index(s["slug"]) if s["slug"] in ("sunrise", "lantern", "redwood", "arctic", "moons", "quiet", "north") else -1):
        media(add(s["slug"], "Movie", t(s["title"]), ParentId="lib-movies", **about(s)), s["minutes"])
    seen = lambda id, pct: I[id]["UserData"].update(PlaybackPositionTicks=int(I[id]["RunTimeTicks"] * pct / 100), PlayedPercentage=pct)
    for s in SHOWS:
        add(s["slug"], "Series", t(s["title"]), ParentId="lib-shows", ChildCount=1, **about(s)); sid = s["slug"] + "-z1"; sea = f"{t(W['season'])} 1"
        add(sid, "Season", sea, SeriesId=s["slug"], SeriesName=t(s["title"]), IndexNumber=1, ParentId=s["slug"], ChildCount=8, SeriesPrimaryImageTag="p")
        for e in range(1, 9):
            title, text = (EPS[e - 1][0][n], EPS[e - 1][1][n]) if s["slug"] == "atlas" else (f"{t(W['episode'])} {e}", t(s["summary"]))
            media(add(f"{s['slug']}-e{e}", "Episode", title, SeriesId=s["slug"], SeriesName=t(s["title"]), SeasonId=sid, SeasonName=sea, IndexNumber=e, ParentIndexNumber=1, ParentId=sid,
                      SeriesPrimaryImageTag="p", ParentBackdropItemId=s["slug"], ParentBackdropImageTags=["b"], Overview=text), 45)
    seen("orbit", 30); seen("atlas-e3", 60); seen("harbor", 45); seen("glass", 15)
    for k in ("atlas-e1", "atlas-e2", "signal-e1", "signal-e2", "tide-e1"): I[k]["UserData"]["Played"] = True
    for i, (title, artist, art) in enumerate(ALBUMS):
        ar, al = f"ar{i}", f"al{i}-{art}"; add(ar, "MusicArtist", artist)
        add(al, "MusicAlbum", t(title), ParentId="lib-music", AlbumArtist=artist, AlbumArtists=[dict(Id=ar, Name=artist)], ProductionYear=2026 - i % 3, ChildCount=8)
        for k in range(8):
            add(f"{al}-t{k + 1}", "Audio", TRACKS[(k + i) % 8][0][n], Album=t(title), AlbumId=al, AlbumPrimaryImageTag="p", AlbumArtist=artist, Artists=[artist], IndexNumber=k + 1, ParentIndexNumber=1, ParentId=al, RunTimeTicks=40 * T,
                MediaSources=[dict(Id=f"{al}-t{k + 1}", Container="mp3", Bitrate=128000, MediaStreams=[dict(Index=0, Type="Audio", Codec="mp3", Channels=1)])])

def picture(id, kind, width):
    type = mock.ITEMS.get(id, {}).get("Type", "")
    m = re.match(r"al\d+-(\w+)", id); slug = m[1] if m else id.split("-")[0]
    if type == "MusicArtist": slug = ALBUMS[int(id[2:])][2]
    shape = "square" if type in ("Audio", "MusicAlbum", "MusicArtist") else "wide" if kind != "Primary" or type in ("Episode", "CollectionFolder") else "poster"
    p = ART / f"{id}-wide.jpg" if id.startswith("atlas-e") else ART / f"{ {'lib-movies': 'orbit', 'lib-shows': 'atlas', 'lib-music': 'quiet'}.get(id, slug)}-{shape}.jpg"
    if not p.exists(): return mock_picture(id, kind, width)
    im = Image.open(p); w = min(max(width, 60), im.width); b = io.BytesIO(); im.resize((w, round(im.height * w / im.width)), Image.LANCZOS).save(b, "JPEG", quality=92); return b.getvalue()

class H(mock.H):
    def route(self, p, q, body):
        if p.startswith("mock/lang/"): build(p[-2:]); return self.js({})
        if p == "Shows/NextUp" and not q.get("seriesid"): return self.page([mock.ITEMS[k] for k in ("atlas-e4", "signal-e3", "tide-e2", "carto-e1")], q)
        if p == "Items/Latest" and q.get("parentid") == "lib-movies": return self.js([i for i in mock.ITEMS.values() if i["Type"] == "Movie"][2:])
        if p == "UserItems/Resume": return self.page([mock.ITEMS[k] for k in ("orbit", "atlas-e3", "harbor", "glass")], q)
        super().route(p, q, body)
    def media(self, id): return "song1.mp3" if mock.ITEMS[id]["Type"] == "Audio" else "video.mkv"

if __name__ == "__main__":
    assert len(MOVIES) == 10 and len(SHOWS) == 4 and len(EPS) == 8, (len(MOVIES), len(SHOWS), len(EPS))
    mock_picture, mock.picture = mock.picture, picture
    mock.build_media(); build("en"); port = int(sys.argv[2]) if len(sys.argv) > 2 else 8098
    print(f"ready on {port}: {len(mock.ITEMS)} items", flush=True); ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()
