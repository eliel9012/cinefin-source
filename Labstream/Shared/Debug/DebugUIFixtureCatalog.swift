#if DEBUG
import Foundation
import PMSKit

/// Small synthetic catalog used only by DEBUG agent/UI-test launches. It exercises the real Home,
/// Libraries, navigation, and detail views without network credentials or a parallel mock UI.
/// Production launches never compile this catalog.
///
/// Every title, synopsis, and name here is invented for the fixture, and Jellyfin/Emby items carry
/// synthetic image refs that `DebugFixtureArtwork` draws locally, so store screenshots taken from
/// this catalog contain no third-party content. Copy is localized for the app's languages so a
/// `-AppleLanguages` launch produces a fully localized page.
@MainActor
enum DebugUIFixtureCatalog {
    struct HomeContent {
        let hubs: [Hub]
        let mediaBrowserLibraries: [MediaBrowserHomeLibraryLink]
        let mediaBrowserRails: [MediaBrowserHomeRail]
    }

    static var isBrowseEnabled: Bool {
        DebugUITestLaunchConfiguration.usesBrowseFixture
    }

    /// Container and rows used by the real `ContainerBrowserView` in the season-surface UI
    /// contract test. Keeping this catalog-only means the test exercises shipping UI without
    /// credentials, a server, or a parallel mock implementation.
    static let seasonContainer = MediaItem(
        ratingKey: "tv-season-surface",
        title: "Season 1",
        type: "season",
        grandparentTitle: "Fixture Series",
        parentTitle: "Fixture Series",
        index: 1
    )

    static func containerChildren(for container: MediaItem) -> [MediaItem]? {
        if DebugUITestLaunchConfiguration.fixtureKind == .season,
           container.ratingKey == seasonContainer.ratingKey {
            return [
                MediaItem(ratingKey: "tv-season-surface-e1", title: "The First Stream",
                          type: "episode", duration: 2_700_000,
                          grandparentTitle: "Fixture Series", parentTitle: "Season 1",
                          parentIndex: 1, index: 1),
                MediaItem(ratingKey: "tv-season-surface-e2", title: "Nothing Stored Locally",
                          type: "episode", duration: 2_760_000,
                          grandparentTitle: "Fixture Series", parentTitle: "Season 1",
                          parentIndex: 1, index: 2),
            ]
        }
        guard isBrowseEnabled else { return nil }
        let backend = DebugUITestLaunchConfiguration.initialBackend ?? .plex
        for spec in shows {
            let showKey = ratingKey(spec.slug, backend)
            if container.ratingKey == showKey {
                return (1...spec.seasons).map { season(spec, number: $0, backend: backend) }
            }
            for number in 1...spec.seasons where container.ratingKey == "\(showKey)-s\(number)" {
                return episodes(spec, season: number, backend: backend)
            }
        }
        return nil
    }

    /// Resolves a `--ui-testing-open-item` slug (`orbit`, `atlas`, `atlas-s1`, `atlas-s1-e3`) to
    /// its fixture item so screenshot runs can land on a detail without synthetic taps.
    static func item(slug: String, backend: MediaBackendKind) -> MediaItem? {
        let key = ratingKey(slug, backend)
        if let spec = movies.first(where: { $0.slug == slug }) { return movie(spec, backend: backend) }
        for spec in shows {
            let showKey = ratingKey(spec.slug, backend)
            if key == showKey { return show(spec, backend: backend) }
            for number in 1...spec.seasons {
                if key == "\(showKey)-s\(number)" { return season(spec, number: number, backend: backend) }
                if let match = episodes(spec, season: number, backend: backend)
                    .first(where: { $0.ratingKey == key }) {
                    return match
                }
            }
        }
        return nil
    }

    static func homeContent(for backend: MediaBackendKind) -> HomeContent? {
        guard isBrowseEnabled else { return nil }
        let rows = fixtureItems(backend: backend)
        if backend == .plex {
            var hubs = [
                Hub(title: "Continue Watching", hubIdentifier: "fixture-resume", metadata: Array(rows.prefix(4))),
                // A recently-added key makes this rail View All–eligible, so fixture
                // tests exercise the tvOS trailing View All card in the lazy rail.
                Hub(key: "/library/sections/1/recentlyAdded", title: "Recently Added",
                    hubIdentifier: "fixture-latest", metadata: rows),
            ]
            // Enough additional shelves that Home's LazyVStack must realize and
            // derealize rows during vertical traversal — the regime where SwiftUI's
            // DynamicContainer item removal runs (2026-07-21 manual-session crash).
            for shelf in 1...6 {
                hubs.append(Hub(title: shelfTitles[shelf - 1],
                                hubIdentifier: "fixture-shelf-\(shelf)",
                                metadata: shelfItems(backend: backend, shelf: shelf)))
            }
            return HomeContent(
                hubs: hubs,
                mediaBrowserLibraries: [],
                mediaBrowserRails: [])
        }

        let movieItems = movies.map { movie($0, backend: backend) }
        let showItems = shows.map { show($0, backend: backend) }
        func rail(_ slug: String, _ season: Int, _ number: Int, watchedMinutes: Int? = nil) -> MediaItem? {
            guard let spec = shows.first(where: { $0.slug == slug }) else { return nil }
            return Self.episode(spec, season: season, index: number, backend: backend,
                           viewOffset: watchedMinutes.map { $0 * 60_000 })
        }
        let resume: [MediaItem] = [
            movie(movies[0], backend: backend, viewOffset: 36 * 60_000),
            rail("atlas", 1, 3, watchedMinutes: 21),
            movie(movies[1], backend: backend, viewOffset: 52 * 60_000),
            movie(movies[4], backend: backend, viewOffset: 18 * 60_000),
        ].compactMap { $0 }
        let nextUp = [rail("atlas", 1, 4), rail("signal", 1, 3),
                      rail("tide", 1, 2), rail("carto", 1, 5)].compactMap { $0 }
        let moviesTitle = String(localized: "Movies")
        let showsTitle = String(localized: "TV Shows")
        return HomeContent(
            hubs: [],
            mediaBrowserLibraries: mediaBrowserLibraries,
            mediaBrowserRails: [
                MediaBrowserHomeRail(id: "fixture-resume", title: String(localized: "Continue Watching"),
                                     items: resume, destination: nil),
                MediaBrowserHomeRail(id: "fixture-next-up", title: String(localized: "Next Up"),
                                     items: nextUp, destination: nil),
                MediaBrowserHomeRail(id: "fixture-latest",
                                     title: String(localized: "Recently Added \(moviesTitle)"),
                                     items: Array(movieItems.reversed()), destination: nil),
                MediaBrowserHomeRail(id: "fixture-latest-shows",
                                     title: String(localized: "Recently Added \(showsTitle)"),
                                     items: showItems, destination: nil),
            ])
    }

    static func libraryRootItems(for backend: MediaBackendKind) -> [LibraryRootItem]? {
        guard isBrowseEnabled else { return nil }
        switch backend {
        case .plex:
            return [
                LibraryRootItem(plex: PlexSection(key: "1", title: "Movies", type: "movie")),
                LibraryRootItem(plex: PlexSection(key: "2", title: "TV Shows", type: "show")),
            ]
        case .jellyfin:
            return mediaBrowserLibraries.map {
                LibraryRootItem(jellyfin: MediaBrowserLibraryLink(id: $0.id,
                                                                  title: $0.title,
                                                                  collectionType: $0.collectionType))
            }
        case .emby:
            return mediaBrowserLibraries.map {
                LibraryRootItem(emby: MediaBrowserLibraryLink(id: $0.id,
                                                              title: $0.title,
                                                              collectionType: $0.collectionType))
            }
        }
    }

    /// Library enumeration shared by the Mac sidebar and the library pickers.
    static func catalogDescriptors(for backend: MediaBackendKind) -> [LibraryCatalogDescriptor]? {
        guard isBrowseEnabled, backend == .jellyfin else { return nil }
        let music = MediaBrowserLibraryLink(id: "music", title: String(localized: "Music"), collectionType: "music")
        return (mediaBrowserLibraries.map {
            MediaBrowserLibraryLink(id: $0.id, title: $0.title, collectionType: $0.collectionType)
        } + [music]).map { LibraryCatalogDescriptor(mediaBrowser: $0, backend: backend) }
    }

    /// Title-substring matches over the fixture rows, so agent runs can drive the real Search
    /// root and its pushed detail without a server.
    static func searchResults(query: String, backend: MediaBackendKind) -> SearchResults? {
        guard isBrowseEnabled else { return nil }
        let pool = backend == .plex
            ? fixtureItems(backend: backend)
            : movies.map { movie($0, backend: backend) } + shows.map { show($0, backend: backend) }
        let matches = pool.filter { $0.title.localizedCaseInsensitiveContains(query) }
        let title = backend == .plex ? "Movies" : String(localized: "Movies")
        return SearchResults(groups: [
            SearchResultGroup(id: "fixture-search", libraryID: "1", title: title,
                              hubs: [Hub(title: title, hubIdentifier: "fixture-search-movies",
                                         metadata: matches)],
                              backendID: backend.rawValue),
        ])
    }

    private static var mediaBrowserLibraries: [MediaBrowserHomeLibraryLink] {
        [
            MediaBrowserHomeLibraryLink(id: "movies", title: String(localized: "Movies"), collectionType: "movies"),
            MediaBrowserHomeLibraryLink(id: "shows", title: String(localized: "TV Shows"), collectionType: "tvshows"),
        ]
    }

    // MARK: - Plex shelves (tvOS lazy-rail regression coverage; English-only)

    /// Store-safe, plainly fictional merchandising copy. Keep test mechanics in identifiers rather
    /// than visible labels so credential-free screenshots still represent the shipping experience.
    private static let shelfTitles = [
        "Recommended For You", "Science Fiction", "Award Winners",
        "New Releases", "Popular Movies", "Stories From the Sea",
    ]

    private static let syntheticShelfItemTitles = [
        "Glass Horizon", "Echoes of Titan", "The Last Meridian", "Paper Moons",
        "Midnight Current", "Arctic Signal", "Second Sunrise", "The Quiet Engine",
        "Distant Harbor", "After the Aurora", "Redwood Sky", "The Far Lantern",
    ]

    private static func shelfItems(backend: MediaBackendKind, shelf: Int) -> [MediaItem] {
        let prefix = backend.rawValue
        return (0..<12).map { index in
            MediaItem(ratingKey: "\(prefix)-shelf\(shelf)-\(index)",
                      title: syntheticShelfItemTitles[
                        (index + shelf - 1) % syntheticShelfItemTitles.count
                      ],
                      type: "movie",
                      duration: 5_400_000, year: 2020 + (index % 6))
        }
    }

    /// The six-row set the Plex hubs, the TV UI tests, and the agent scripts expect.
    private static func fixtureItems(backend: MediaBackendKind) -> [MediaItem] {
        let byslug = { (slug: String) in movies.first { $0.slug == slug } }
        var rows: [MediaItem] = []
        if let orbit = byslug("orbit") { rows.append(movie(orbit, backend: backend, viewOffset: 2_160_000)) }
        if let harbor = byslug("harbor") { rows.append(movie(harbor, backend: backend)) }
        if let atlas = shows.first(where: { $0.slug == "atlas" }) { rows.append(show(atlas, backend: backend)) }
        for slug in ["quiet", "north"] {
            if let spec = byslug(slug) { rows.append(movie(spec, backend: backend)) }
        }
        if let signal = shows.first(where: { $0.slug == "signal" }) { rows.append(show(signal, backend: backend)) }
        return rows
    }

    // MARK: - Localization

    /// Index into the `[en, de, es, fr, it, pt-BR]` arrays below, following the app's resolved
    /// UI language so fixture copy always matches the chrome around it.
    private nonisolated static let languageIndex: Int = {
        let language = (Bundle.main.preferredLocalizations.first ?? "en").lowercased()
        let order = ["en", "de", "es", "fr", "it", "pt"]
        return order.firstIndex { language.hasPrefix($0) } ?? 0
    }()

    private nonisolated static func t(_ values: [String]) -> String {
        values.indices.contains(languageIndex) ? values[languageIndex] : values[0]
    }

    private enum Genre {
        case scifi, drama, adventure, mystery, family, thriller

        var tag: Tag {
            switch self {
            case .scifi: Tag(tag: t(["Science Fiction", "Science-Fiction", "Ciencia ficción", "Science-fiction", "Fantascienza", "Ficção científica"]))
            case .drama: Tag(tag: t(["Drama", "Drama", "Drama", "Drame", "Drammatico", "Drama"]))
            case .adventure: Tag(tag: t(["Adventure", "Abenteuer", "Aventura", "Aventure", "Avventura", "Aventura"]))
            case .mystery: Tag(tag: t(["Mystery", "Mystery", "Misterio", "Mystère", "Mistero", "Mistério"]))
            case .family: Tag(tag: t(["Family", "Familie", "Familiar", "Famille", "Famiglia", "Família"]))
            case .thriller: Tag(tag: t(["Thriller", "Thriller", "Suspense", "Thriller", "Thriller", "Suspense"]))
            }
        }
    }

    // MARK: - Catalog

    private struct MovieSpec {
        let slug: String
        let title: [String]
        let year: Int
        let minutes: Int
        let rating: Double
        let contentRating: String
        let genres: [Genre]
        let tagline: [String]?
        let summary: [String]
        let director: String
        let cast: [String]
    }

    private struct ShowSpec {
        let slug: String
        let title: [String]
        let year: Int
        let rating: Double
        let contentRating: String
        let genres: [Genre]
        let tagline: [String]?
        let summary: [String]
        let seasons: Int
        let episodesPerSeason: Int
        let creator: String
        let cast: [String]
    }

    private static let movies: [MovieSpec] = [
        MovieSpec(slug: "orbit",
                  title: ["The Long Orbit", "Die lange Umlaufbahn", "La órbita larga", "La Longue Orbite", "L'orbita lunga", "A Longa Órbita"],
                  year: 2026, minutes: 119, rating: 8.2, contentRating: "PG-13", genres: [.scifi, .drama],
                  tagline: ["Some signals should stay distant.", "Manche Signale sollten fern bleiben.", "Hay señales que deberían seguir lejos.", "Certains signaux devraient rester lointains.", "Alcuni segnali dovrebbero restare lontani.", "Alguns sinais deveriam continuar distantes."],
                  summary: [
                    "A research crew follows a signal beyond the mapped edge of the solar system, where every transmission challenges what they thought they knew about the mission and one another.",
                    "Eine Forschungscrew folgt einem Signal über den kartierten Rand des Sonnensystems hinaus, wo jede Übertragung infrage stellt, was sie über die Mission und einander zu wissen glaubten.",
                    "Una tripulación de investigación sigue una señal más allá del borde conocido del sistema solar, donde cada transmisión desafía lo que creían saber sobre la misión y sobre sí mismos.",
                    "Un équipage de chercheurs suit un signal au-delà des confins cartographiés du système solaire, où chaque transmission remet en question ce qu'ils croyaient savoir de leur mission et les uns des autres.",
                    "Un equipaggio di ricerca segue un segnale oltre il confine conosciuto del sistema solare, dove ogni trasmissione mette in dubbio ciò che credevano di sapere sulla missione e su se stessi.",
                    "Uma equipe de pesquisa segue um sinal além da borda mapeada do sistema solar, onde cada transmissão desafia o que acreditavam saber sobre a missão e sobre si mesmos.",
                  ],
                  director: "Iris Chen", cast: ["Mara Voss", "Elias North", "Sana Vale"]),
        MovieSpec(slug: "harbor",
                  title: ["Harbor Lights", "Hafenlichter", "Luces del puerto", "Les Feux du port", "Luci del porto", "Luzes do Porto"],
                  year: 2025, minutes: 109, rating: 7.6, contentRating: "PG", genres: [.drama, .family],
                  tagline: ["Every light leads someone home.", "Jedes Licht führt jemanden nach Hause.", "Cada luz guía a alguien a casa.", "Chaque lumière ramène quelqu'un chez soi.", "Ogni luce riporta qualcuno a casa.", "Toda luz guia alguém para casa."],
                  summary: [
                    "A family returns to the island where their story began and finds the old lighthouse still keeping watch.",
                    "Eine Familie kehrt auf die Insel zurück, auf der ihre Geschichte begann, und findet den alten Leuchtturm noch immer wachend.",
                    "Una familia regresa a la isla donde empezó su historia y descubre que el viejo faro sigue vigilando.",
                    "Une famille retourne sur l'île où tout a commencé et découvre que le vieux phare veille toujours.",
                    "Una famiglia torna sull'isola dove tutto è iniziato e trova il vecchio faro ancora di guardia.",
                    "Uma família volta à ilha onde sua história começou e encontra o velho farol ainda de vigia.",
                  ],
                  director: "Tomas Reyes", cast: ["Ana Lund", "Felix Marr", "June Okafor"]),
        MovieSpec(slug: "quiet",
                  title: ["A Quiet Current", "Eine stille Strömung", "Una corriente tranquila", "Un courant tranquille", "Una corrente silenziosa", "Uma Corrente Silenciosa"],
                  year: 2024, minutes: 97, rating: 7.1, contentRating: "PG", genres: [.drama],
                  tagline: nil,
                  summary: [
                    "Two strangers share a sailboat along a quiet coast and a summer that changes both of them.",
                    "Zwei Fremde teilen sich ein Segelboot an einer stillen Küste – und einen Sommer, der beide verändert.",
                    "Dos desconocidos comparten un velero por una costa tranquila y un verano que los cambia a ambos.",
                    "Deux inconnus partagent un voilier le long d'une côte paisible, et un été qui les transforme tous les deux.",
                    "Due sconosciuti condividono una barca a vela lungo una costa tranquilla e un'estate che li cambia entrambi.",
                    "Dois desconhecidos dividem um veleiro por uma costa tranquila e um verão que muda os dois.",
                  ],
                  director: "Lena Holt", cast: ["Noah Brandt", "Ilse Varga"]),
        MovieSpec(slug: "north",
                  title: ["Northbound", "Nordwärts", "Rumbo al norte", "Cap au nord", "Verso nord", "Rumo ao Norte"],
                  year: 2026, minutes: 101, rating: 7.8, contentRating: "PG-13", genres: [.adventure],
                  tagline: nil,
                  summary: [
                    "A pilot and her daughter race the polar night to reach a research camp gone silent.",
                    "Eine Pilotin und ihre Tochter fliegen gegen die Polarnacht an, um ein verstummtes Forschungslager zu erreichen.",
                    "Una piloto y su hija desafían la noche polar para llegar a un campamento científico que ha dejado de responder.",
                    "Une pilote et sa fille défient la nuit polaire pour rejoindre un camp de recherche devenu silencieux.",
                    "Una pilota e sua figlia sfidano la notte polare per raggiungere un campo di ricerca rimasto in silenzio.",
                    "Uma piloto e sua filha enfrentam a noite polar para chegar a um acampamento de pesquisa que ficou em silêncio.",
                  ],
                  director: "Erik Sand", cast: ["Kaia Moreno", "Lily Moreno"]),
        MovieSpec(slug: "glass",
                  title: ["Glass Horizon", "Gläserner Horizont", "Horizonte de cristal", "Horizon de verre", "Orizzonte di vetro", "Horizonte de Vidro"],
                  year: 2025, minutes: 112, rating: 7.4, contentRating: "PG-13", genres: [.scifi, .mystery],
                  tagline: nil,
                  summary: [
                    "In a desert city that never sees night, an architect uncovers why the sun refuses to set.",
                    "In einer Wüstenstadt ohne Nacht findet eine Architektin heraus, warum die Sonne nicht untergeht.",
                    "En una ciudad del desierto donde nunca anochece, una arquitecta descubre por qué el sol se niega a ponerse.",
                    "Dans une ville du désert qui ne connaît pas la nuit, une architecte découvre pourquoi le soleil refuse de se coucher.",
                    "In una città del deserto dove non cala mai la notte, un'architetta scopre perché il sole si rifiuta di tramontare.",
                    "Numa cidade no deserto onde nunca anoitece, uma arquiteta descobre por que o sol se recusa a se pôr.",
                  ],
                  director: "Samir Haddad", cast: ["Rhea Castillo", "Oren Pike"]),
        MovieSpec(slug: "moons",
                  title: ["Paper Moons", "Papiermonde", "Lunas de papel", "Lunes de papier", "Lune di carta", "Luas de Papel"],
                  year: 2024, minutes: 94, rating: 7.9, contentRating: "G", genres: [.family],
                  tagline: nil,
                  summary: [
                    "A young inventor builds three moons out of paper and wakes up to find them glowing in the sky.",
                    "Eine junge Erfinderin bastelt drei Monde aus Papier – und am nächsten Morgen leuchten sie am Himmel.",
                    "Una joven inventora construye tres lunas de papel y despierta para verlas brillar en el cielo.",
                    "Une jeune inventrice fabrique trois lunes en papier et se réveille en les voyant briller dans le ciel.",
                    "Una giovane inventrice costruisce tre lune di carta e al risveglio le trova accese nel cielo.",
                    "Uma jovem inventora faz três luas de papel e acorda com elas brilhando no céu.",
                  ],
                  director: "Mei Tanaka", cast: ["Poppy Hale", "Arlo Vance"]),
        MovieSpec(slug: "arctic",
                  title: ["Arctic Signal", "Arktisches Signal", "Señal ártica", "Signal arctique", "Segnale artico", "Sinal Ártico"],
                  year: 2025, minutes: 106, rating: 7.2, contentRating: "PG-13", genres: [.thriller],
                  tagline: nil,
                  summary: [
                    "A radio operator at the top of the world hears a voice that should not exist.",
                    "Ein Funker am Ende der Welt hört eine Stimme, die es nicht geben dürfte.",
                    "Un operador de radio en el fin del mundo escucha una voz que no debería existir.",
                    "Un opérateur radio au bout du monde entend une voix qui ne devrait pas exister.",
                    "Un operatore radio ai confini del mondo sente una voce che non dovrebbe esistere.",
                    "Um operador de rádio no fim do mundo ouve uma voz que não deveria existir.",
                  ],
                  director: "Viktor Lindqvist", cast: ["Hal Brenner", "Nadia Sorel"]),
        MovieSpec(slug: "redwood",
                  title: ["Redwood Sky", "Mammutbaumhimmel", "Cielo de secuoyas", "Le Ciel des séquoias", "Cielo di sequoie", "Céu de Sequoias"],
                  year: 2023, minutes: 103, rating: 7.0, contentRating: "PG", genres: [.adventure, .family],
                  tagline: nil,
                  summary: [
                    "Three friends spend one last summer mapping the oldest forest they know.",
                    "Drei Freunde verbringen einen letzten Sommer damit, den ältesten Wald zu kartieren, den sie kennen.",
                    "Tres amigos pasan un último verano cartografiando el bosque más antiguo que conocen.",
                    "Trois amis passent un dernier été à cartographier la plus vieille forêt qu'ils connaissent.",
                    "Tre amici trascorrono un'ultima estate a mappare la foresta più antica che conoscono.",
                    "Três amigos passam um último verão mapeando a floresta mais antiga que conhecem.",
                  ],
                  director: "Grace Whitfield", cast: ["Milo Grant", "Tess Avery", "Ben Ito"]),
        MovieSpec(slug: "lantern",
                  title: ["The Far Lantern", "Die ferne Laterne", "La linterna lejana", "La Lanterne lointaine", "La lanterna lontana", "A Lanterna Distante"],
                  year: 2026, minutes: 98, rating: 7.5, contentRating: "PG", genres: [.mystery, .drama],
                  tagline: nil,
                  summary: [
                    "Each night a lantern appears across the valley, and a retired teacher decides to follow it.",
                    "Jede Nacht erscheint eine Laterne auf der anderen Seite des Tals, und ein pensionierter Lehrer beschließt, ihr zu folgen.",
                    "Cada noche aparece una linterna al otro lado del valle, y un maestro jubilado decide seguirla.",
                    "Chaque nuit, une lanterne apparaît de l'autre côté de la vallée, et un instituteur à la retraite décide de la suivre.",
                    "Ogni notte una lanterna compare dall'altra parte della valle, e un insegnante in pensione decide di seguirla.",
                    "Toda noite uma lanterna aparece do outro lado do vale, e um professor aposentado decide segui-la.",
                  ],
                  director: "Paolo Ferri", cast: ["Walter Brook", "Clara Nyberg"]),
        MovieSpec(slug: "sunrise",
                  title: ["Second Sunrise", "Zweiter Sonnenaufgang", "Segundo amanecer", "Second Lever de soleil", "Seconda alba", "Segundo Amanhecer"],
                  year: 2025, minutes: 115, rating: 7.7, contentRating: "PG-13", genres: [.scifi, .drama],
                  tagline: nil,
                  summary: [
                    "When a second sun appears over the ocean, a small coastal town has one day to understand it.",
                    "Als über dem Meer eine zweite Sonne aufgeht, hat eine kleine Küstenstadt einen Tag, um sie zu verstehen.",
                    "Cuando un segundo sol aparece sobre el océano, un pequeño pueblo costero tiene un día para entenderlo.",
                    "Quand un second soleil apparaît au-dessus de l'océan, une petite ville côtière a une journée pour le comprendre.",
                    "Quando un secondo sole compare sull'oceano, una piccola città costiera ha un giorno per capirlo.",
                    "Quando um segundo sol surge sobre o oceano, uma pequena cidade litorânea tem um dia para entendê-lo.",
                  ],
                  director: "Amara Diallo", cast: ["Jonah Pell", "Rosa Quint"]),
    ]

    private static let shows: [ShowSpec] = [
        ShowSpec(slug: "atlas",
                 title: ["Atlas Station", "Station Atlas", "Estación Atlas", "Station Atlas", "Stazione Atlas", "Estação Atlas"],
                 year: 2026, rating: 8.4, contentRating: "TV-14", genres: [.scifi, .drama],
                 tagline: ["Hold the line.", "Haltet durch.", "Resistir.", "Tenir bon.", "Resistere.", "Aguentar firme."],
                 summary: [
                    "Engineers keep an impossible station alive at the edge of the solar system, one repair at a time.",
                    "Ingenieure halten am Rand des Sonnensystems eine unmögliche Station am Leben – eine Reparatur nach der anderen.",
                    "Un equipo de ingenieros mantiene con vida una estación imposible en el borde del sistema solar, reparación tras reparación.",
                    "Des ingénieurs maintiennent en vie une station impossible aux confins du système solaire, une réparation à la fois.",
                    "Un gruppo di ingegneri tiene in vita una stazione impossibile ai confini del sistema solare, una riparazione alla volta.",
                    "Engenheiros mantêm viva uma estação impossível na borda do sistema solar, um reparo de cada vez.",
                 ],
                 seasons: 2, episodesPerSeason: 8, creator: "Dana Okoro",
                 cast: ["Rafael Stone", "Yuki Arden", "Mina Kovac"]),
        ShowSpec(slug: "signal",
                 title: ["Signal House", "Das Signalhaus", "La casa de la señal", "La Maison du signal", "La casa del segnale", "A Casa do Sinal"],
                 year: 2025, rating: 8.0, contentRating: "TV-14", genres: [.mystery],
                 tagline: nil,
                 summary: [
                    "A family moves into an old radio house and starts receiving broadcasts from next week.",
                    "Eine Familie zieht in ein altes Funkhaus und empfängt plötzlich Sendungen aus der nächsten Woche.",
                    "Una familia se muda a una vieja casa de radio y empieza a recibir emisiones de la semana que viene.",
                    "Une famille s'installe dans une ancienne maison radio et commence à capter des émissions de la semaine prochaine.",
                    "Una famiglia si trasferisce in una vecchia casa radio e inizia a ricevere trasmissioni dalla settimana successiva.",
                    "Uma família se muda para uma antiga casa de rádio e começa a receber transmissões da semana que vem.",
                 ],
                 seasons: 1, episodesPerSeason: 6, creator: "Hugo Laine", cast: ["Ellen Ward", "Sam Ruiz"]),
        ShowSpec(slug: "tide",
                 title: ["Tidewater", "Gezeiten", "Marea", "Marées", "Maree", "Maré"],
                 year: 2024, rating: 7.8, contentRating: "TV-PG", genres: [.drama],
                 tagline: nil,
                 summary: [
                    "In a fishing village, three generations of one family weather the storm of the century.",
                    "In einem Fischerdorf trotzen drei Generationen einer Familie dem Sturm des Jahrhunderts.",
                    "En un pueblo pesquero, tres generaciones de una familia resisten la tormenta del siglo.",
                    "Dans un village de pêcheurs, trois générations d'une même famille affrontent la tempête du siècle.",
                    "In un villaggio di pescatori, tre generazioni di una famiglia affrontano la tempesta del secolo.",
                    "Numa vila de pescadores, três gerações de uma família enfrentam a tempestade do século.",
                 ],
                 seasons: 1, episodesPerSeason: 6, creator: "Moira Keane", cast: ["Owen Daly", "Brigid Shaw"]),
        ShowSpec(slug: "carto",
                 title: ["The Cartographers", "Die Kartografen", "Los cartógrafos", "Les Cartographes", "I cartografi", "Os Cartógrafos"],
                 year: 2026, rating: 8.1, contentRating: "TV-PG", genres: [.adventure],
                 tagline: nil,
                 summary: [
                    "A team of mapmakers charts islands that appear on no map, and each one hides a secret.",
                    "Ein Team von Kartografen vermisst Inseln, die auf keiner Karte stehen – und jede birgt ein Geheimnis.",
                    "Un equipo de cartógrafos traza islas que no aparecen en ningún mapa, y cada una esconde un secreto.",
                    "Une équipe de cartographes relève des îles absentes de toutes les cartes, chacune cachant un secret.",
                    "Una squadra di cartografi mappa isole che non compaiono su nessuna carta, e ognuna nasconde un segreto.",
                    "Uma equipe de cartógrafos mapeia ilhas que não aparecem em mapa nenhum, e cada uma esconde um segredo.",
                 ],
                 seasons: 1, episodesPerSeason: 6, creator: "Leo Amari", cast: ["Ines Navarro", "Kofi Mensah"]),
    ]

    /// Atlas Station season 1 carries written episodes; every other season uses numbered titles.
    private static let atlasSeasonOne: [(title: [String], summary: [String])] = [
        (["First Light", "Erstes Licht", "Primera luz", "Première lumière", "Prima luce", "Primeira Luz"],
         ["The new crew arrives as the station's main reactor flickers.", "Die neue Crew trifft ein, während der Hauptreaktor der Station flackert.", "La nueva tripulación llega mientras el reactor principal parpadea.", "La nouvelle équipe arrive alors que le réacteur principal vacille.", "Il nuovo equipaggio arriva mentre il reattore principale vacilla.", "A nova equipe chega enquanto o reator principal da estação oscila."]),
        (["Pressure", "Druck", "Presión", "Pression", "Pressione", "Pressão"],
         ["A hull breach forces an impossible choice.", "Ein Hüllenbruch erzwingt eine unmögliche Entscheidung.", "Una brecha en el casco obliga a tomar una decisión imposible.", "Une brèche dans la coque impose un choix impossible.", "Una falla nello scafo impone una scelta impossibile.", "Uma ruptura no casco força uma escolha impossível."]),
        (["The Long Shift", "Die lange Schicht", "El turno largo", "La Longue Garde", "Il turno lungo", "O Turno Longo"],
         ["Forty hours without sleep, and the comms array is still dark.", "Vierzig Stunden ohne Schlaf, und die Funkanlage bleibt stumm.", "Cuarenta horas sin dormir y las comunicaciones siguen caídas.", "Quarante heures sans sommeil, et l'antenne reste muette.", "Quaranta ore senza dormire e le comunicazioni sono ancora mute.", "Quarenta horas sem dormir, e as comunicações continuam mudas."]),
        (["Cold Start", "Kaltstart", "Arranque en frío", "Démarrage à froid", "Avvio a freddo", "Partida a Frio"],
         ["Restarting the station means trusting a machine nobody understands.", "Den Neustart zu wagen heißt, einer Maschine zu vertrauen, die niemand versteht.", "Reiniciar la estación implica confiar en una máquina que nadie entiende.", "Redémarrer la station, c'est se fier à une machine que personne ne comprend.", "Riavviare la stazione significa fidarsi di una macchina che nessuno capisce.", "Reiniciar a estação significa confiar numa máquina que ninguém entende."]),
        (["Drift", "Drift", "Deriva", "Dérive", "Deriva", "Deriva"],
         ["The station slips from its orbit by a few meters a day.", "Die Station verlässt ihre Umlaufbahn um ein paar Meter pro Tag.", "La estación se desvía de su órbita unos metros cada día.", "La station dérive de quelques mètres par jour hors de son orbite.", "La stazione scivola fuori orbita di qualche metro al giorno.", "A estação sai da órbita alguns metros por dia."]),
        (["Spare Parts", "Ersatzteile", "Piezas de repuesto", "Pièces détachées", "Pezzi di ricambio", "Peças de Reposição"],
         ["A supply drop arrives with the wrong cargo, or so it seems.", "Eine Versorgungslieferung bringt die falsche Fracht – scheinbar.", "Llega un envío de suministros con la carga equivocada, o eso parece.", "Un ravitaillement arrive avec la mauvaise cargaison, du moins en apparence.", "Arriva un rifornimento con il carico sbagliato, o così sembra.", "Chega um suprimento com a carga errada, ou assim parece."]),
        (["Quiet Hours", "Stille Stunden", "Horas de silencio", "Heures calmes", "Ore silenziose", "Horas de Silêncio"],
         ["During the blackout, the crew finally talks.", "Während des Stromausfalls redet die Crew endlich miteinander.", "Durante el apagón, la tripulación por fin habla.", "Pendant la panne, l'équipage se parle enfin.", "Durante il blackout, l'equipaggio finalmente parla.", "Durante o apagão, a equipe finalmente conversa."]),
        (["Hold the Line", "Haltet durch", "Resistir", "Tenir bon", "Resistere", "Aguentar Firme"],
         ["Everything they built is tested in a single night.", "Alles, was sie aufgebaut haben, wird in einer einzigen Nacht auf die Probe gestellt.", "Todo lo que construyeron se pone a prueba en una sola noche.", "Tout ce qu'ils ont construit est mis à l'épreuve en une seule nuit.", "Tutto ciò che hanno costruito viene messo alla prova in una sola notte.", "Tudo o que construíram é posto à prova numa única noite."]),
    ]

    // MARK: - Item builders

    private static func ratingKey(_ slug: String, _ backend: MediaBackendKind) -> String {
        "\(backend.rawValue)-\(slug)"
    }

    /// Synthetic Jellyfin/Emby image ref. Plex fixture rows stay art-free (their UI tests predate
    /// the artwork and assert only on text).
    private static func image(_ key: String, _ type: String, _ backend: MediaBackendKind) -> String? {
        backend == .plex ? nil : "\(backend.rawValue)://item/\(key)/\(type)?tag=fixture"
    }

    private static func movie(_ spec: MovieSpec, backend: MediaBackendKind,
                              viewOffset: Int? = nil) -> MediaItem {
        let key = ratingKey(spec.slug, backend)
        let duration = spec.minutes * 60_000
        let chapters: [Chapter]? = spec.slug == "orbit" ? [
            Chapter(id: 1, tag: t(["Departure", "Aufbruch", "Partida", "Départ", "Partenza", "Partida"]), startTimeOffset: 0),
            Chapter(id: 2, tag: t(["The Signal", "Das Signal", "La señal", "Le Signal", "Il segnale", "O Sinal"]), startTimeOffset: 1_800_000),
            Chapter(id: 3, tag: t(["Beyond the Map", "Jenseits der Karte", "Más allá del mapa", "Au-delà de la carte", "Oltre la mappa", "Além do Mapa"]), startTimeOffset: 4_200_000),
        ] : nil
        return MediaItem(ratingKey: key, title: t(spec.title), type: "movie",
                         duration: duration, viewOffset: viewOffset, year: spec.year,
                         summary: t(spec.summary),
                         thumb: image(key, "Primary", backend), art: image(key, "Backdrop", backend),
                         media: [
                            Media(id: 1, bitrate: 24_000, width: 3_840, height: 2_160,
                                  videoCodec: "hevc", audioCodec: "eac3", container: "mkv", part: []),
                         ],
                         chapters: chapters,
                         rating: spec.rating, contentRating: spec.contentRating,
                         tagline: spec.tagline.map(t),
                         genres: spec.genres.map(\.tag),
                         roles: spec.cast.map { Tag(tag: $0) },
                         directors: [Tag(tag: spec.director)],
                         studios: [Tag(tag: "Northlight Pictures")])
    }

    private static func show(_ spec: ShowSpec, backend: MediaBackendKind) -> MediaItem {
        let key = ratingKey(spec.slug, backend)
        return MediaItem(ratingKey: key, title: t(spec.title), type: "show",
                         year: spec.year, summary: t(spec.summary),
                         thumb: image(key, "Primary", backend), art: image(key, "Backdrop", backend),
                         rating: spec.rating, contentRating: spec.contentRating,
                         tagline: spec.tagline.map(t),
                         genres: spec.genres.map(\.tag),
                         roles: spec.cast.map { Tag(tag: $0) },
                         directors: [Tag(tag: spec.creator)],
                         studios: [Tag(tag: "Northlight Television")],
                         leafCount: spec.seasons * spec.episodesPerSeason)
    }

    private static func seasonTitle(_ number: Int) -> String {
        t(["Season \(number)", "Staffel \(number)", "Temporada \(number)", "Saison \(number)", "Stagione \(number)", "Temporada \(number)"])
    }

    private static func season(_ spec: ShowSpec, number: Int, backend: MediaBackendKind) -> MediaItem {
        let showKey = ratingKey(spec.slug, backend)
        let key = "\(showKey)-s\(number)"
        return MediaItem(ratingKey: key, title: seasonTitle(number), type: "season",
                         year: spec.year + number - 1, summary: t(spec.summary),
                         thumb: image(key, "Primary", backend), art: image(showKey, "Backdrop", backend),
                         grandparentTitle: t(spec.title), grandparentRatingKey: showKey,
                         grandparentThumb: image(showKey, "Primary", backend),
                         parentTitle: t(spec.title), parentRatingKey: showKey,
                         parentThumb: image(showKey, "Primary", backend),
                         index: number, leafCount: spec.episodesPerSeason)
    }

    private static func episodes(_ spec: ShowSpec, season number: Int, backend: MediaBackendKind) -> [MediaItem] {
        (1...spec.episodesPerSeason).map { episode(spec, season: number, index: $0, backend: backend) }
    }

    private static func episode(_ spec: ShowSpec, season number: Int, index: Int,
                                backend: MediaBackendKind, viewOffset: Int? = nil) -> MediaItem {
            let showKey = ratingKey(spec.slug, backend)
            let seasonKey = "\(showKey)-s\(number)"
            let key = "\(seasonKey)-e\(index)"
            let written = spec.slug == "atlas" && number == 1 && atlasSeasonOne.indices.contains(index - 1)
                ? atlasSeasonOne[index - 1] : nil
            let title = written.map { t($0.title) }
                ?? t(["Episode \(index)", "Folge \(index)", "Episodio \(index)", "Épisode \(index)", "Episodio \(index)", "Episódio \(index)"])
            return MediaItem(ratingKey: key, title: title, type: "episode",
                             duration: (42 + (index * 3) % 9) * 60_000,
                             viewOffset: viewOffset,
                             year: spec.year + number - 1,
                             summary: written.map { t($0.summary) } ?? t(spec.summary),
                             thumb: image(key, "Primary", backend), art: image(showKey, "Backdrop", backend),
                             media: [
                                Media(id: 1, bitrate: 12_000, width: 3_840, height: 2_160,
                                      videoCodec: "hevc", audioCodec: "eac3", container: "mkv", part: []),
                             ],
                             contentRating: spec.contentRating,
                             grandparentTitle: t(spec.title), grandparentRatingKey: showKey,
                             grandparentThumb: image(showKey, "Primary", backend),
                             parentTitle: seasonTitle(number), parentRatingKey: seasonKey,
                             parentThumb: image(seasonKey, "Primary", backend),
                             parentIndex: number, index: index)
    }
}
#endif
