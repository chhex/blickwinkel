# Blickwinkel

**Same news, different perspectives.**

A hobby project: Blickwinkel («angle of view») continuously collects articles from about 40
outlets in Switzerland, Germany, Europe, the US and Latin America, in German, English, Spanish
and French, and clusters articles about the same event into **stories**, across languages
(multilingual embeddings with bge-m3 and pgvector).

For each story it shows **who reports** (only outlets with their own text count, not copied
wire stories), **from which side** (the political lean of the reporting outlets, with a hint
when a topic is covered mostly by one side), **how** (clickbait, loaded and judgmental
language, only where it makes sense: politics and society, not sports or obituaries) and
**what is trending**.

The goal is not to decide what is true, but to make visible **who reports what, how, and who
stays silent.**

Built with Spring Boot, Postgres/pgvector, Ollama, Thymeleaf and htmx; self-hosted. The app
and the rest of this documentation are in German.

---

**Dieselbe Nachricht, verschiedene Perspektiven.**

## Ziel

Blickwinkel sammelt laufend die Artikel von rund 40 Medien aus der Schweiz, Deutschland,
Europa, den USA und Lateinamerika, auf Deutsch, Englisch, Spanisch und Französisch. Artikel
über dasselbe Ereignis werden automatisch zu einer **Story** gebündelt, auch über
Sprachgrenzen hinweg.

Pro Story zeigt Blickwinkel:

- **Wer berichtet:** Gezählt werden nur Quellen mit eigenem Text. Übernommene
  Agenturmeldungen und Mantelteile zählen nicht als eigene Stimme.
- **Aus welcher Richtung:** Ein Balken zeigt die Ausrichtung der berichtenden Medien von
  links bis rechts. Wird ein Thema fast nur von einer Seite aufgegriffen, erscheint ein
  Hinweis auf die Tendenz.
- **Wie berichtet wird:** Eine Sprachanalyse weist auf Clickbait, wertende Sprache und
  politisch aufgeladene Begriffe hin. Sie erscheint nur dort, wo sie Sinn ergibt: bei
  Politik, Wirtschaft oder Gesellschaft, nicht bei Sport und nicht bei Trauerfällen.
- **Was gerade wächst:** Stories, über die in den letzten Stunden viele neue Quellen
  berichten, stehen oben unter «Im Trend».

Die Stories lassen sich nach Rubrik, Zeitraum und Anzahl Stimmen filtern, die Artikel nach
Quelle, Sprache, Land und Ausrichtung. Titel und Teaser können auf Knopfdruck übersetzt werden.

Das Ziel ist nicht zu sagen, was wahr ist, sondern sichtbar zu machen, **wer worüber wie
berichtet und wer schweigt.**

## Architektur

Privater News-Vergleich à la Ground News: **Ingest → Embedding → Clustering**, dazu ein
serverseitiges UI.

```
sources.yml ─► SourceSync ─► source, source_feed
RSS-Feeds ──► IngestService ─► article (NEW)
                 EmbeddingService ─► article (EMBEDDED)   Ollama bge-m3
                 ClusteringService ─► article (CLUSTERED) + story
                                     UI  /stories, /einzelmeldungen, /status
                                     API /api/stories
```

Die Pipeline ist über die Status-Spalte in `article` entkoppelt. Ein weiterer
Service (z.B. Scoring in Quarkus) kann auf `CLUSTERED` aufsetzen, ohne diesen
Code zu kennen.

## Stack

- Spring Boot 3.5, Java 21
- Spring `JdbcClient` mit handgeschriebenem SQL, Flyway
- Postgres 17 + pgvector
- Ollama mit `bge-m3` (multilingual, 1024 Dimensionen, DE/FR/ES/EN im selben Raum)
- Rome (RSS/Atom), jsoup (HTML aus Teasern entfernen)
- UI: Thymeleaf, htmx 2.0.11, Pico.css 2.1.1 (beide versioniert unter `static/vendor/`, kein CDN)

## Secrets

Passwörter stehen nur in `.env` (nicht im Repo). Vorlage: `.env.example`.
Ohne `.env` brechen Compose und App bewusst ab, es gibt kein Standardpasswort.

## Lokal entwickeln (Mac)

```bash
cp .env.example .env          # einmalig, Passwort setzen
docker compose up -d          # Postgres, Ollama, lädt bge-m3 einmalig (~1.2 GB)
docker compose logs -f ollama-pull   # warten bis "success"
cd backend 
mvn spring-boot:run           # liest .env selbst, Flyway migriert beim Start
```

Der Build braucht keine Datenbank, nur der laufende Dienst. Lokal startet
Compose die App **nicht** mit (Profil `app`), sie läuft über Maven.

**Bestehende Datenbank:** Postgres übernimmt das Passwort nur beim allerersten
Start eines leeren Volumes. Wer schon Daten hat, setzt in `.env` das bisherige
Passwort (`blickwinkel`) oder beginnt neu mit `docker compose down -v`.

Nach ein paar Minuten: **http://localhost:8080** im Browser, oder per API:

```bash
curl 'http://localhost:8080/api/stories?hours=24&minSources=2' | jq
```

## UI

| Seite | Inhalt |
|---|---|
| `/stories` | Stories mit Quellen-Badges; Suche, Zeitraum oder Datumsbereich, Mindestanzahl Stimmen, Sortierung |
| `/stories/{id}` | alle Artikel einer Story in der Reihenfolge ihres Erscheinens, der erste als «zuerst» markiert; Filter nach Quelle, Sprache und Land |
| `/einzelmeldungen` | Artikel ohne zweite Quelle, mit der ähnlichsten fremden Story. Markiert sind Fälle knapp unter dem Schwellwert: das Werkzeug zum Kalibrieren |
| `/status` | Pipeline-Zähler, Eigenleistung und Sprachanalyse pro Quelle, Zustand jedes Feeds |

**Story-Titel:** der Titel des Artikels, der dem Centroid am nächsten liegt.

**Suche:** Teilwort-Suche über Titel und Teaser, ohne Gross/Klein und Akzente
(«Zurich» findet «Zürich», «Armee» findet «Armeebudget»). Mehrere Begriffe müssen alle
im selben Artikel vorkommen. Eine Story erscheint, wenn mindestens einer ihrer Artikel
passt. Technisch: Trigramm-Index (`pg_trgm`) auf einem normalisierten Ausdruck
(`V4__search.sql`), bewusst ohne sprachabhängiges Stemming, weil vier Sprachen gemischt
sind und deutsche Komposita sonst nicht gefunden würden.

**Stimmen statt Masse:** Viele Quellen übernehmen Texte wörtlich: Agenturmeldungen (EFE,
Keystone-SDA) oder den Mantelteil desselben Hauses (Tagi und BaZ). Ein Artikel gilt als
**Übernahme**, wenn eine andere Quelle in derselben Story vorher einen fast gleichen Titel
hatte (Trigramm-Ähnlichkeit ≥ 0.9, `article.copy_of`). Eine **Stimme** ist eine Quelle mit
mindestens einem eigenen Artikel in der Story. Die Übersicht zählt und filtert nach Stimmen;
Quellen, die in einer Story nur Übernommenes bringen, erscheinen blass. Die Statusseite zeigt
die **Eigenleistung** pro Quelle (Anteil eigener Artikel, 7 Tage).

Warum Titel und nicht Embeddings: Kalibriert am 29.11.2026 mit echten Daten. Bei Embeddings
liegen eigene Texte zum selben Ereignis (bis 0.98) und wörtliche Übernahmen (ab 0.94)
durcheinander. Die Titel-Trigramme trennen sauber: Übernahmen 0.92–1.00, eigene Texte ≤ 0.83.
Übersetzungen gelten bewusst nicht als Übernahme. Bei Agenturmeldungen gilt, wer zuerst
publiziert, als Original.

**Verteilung und Tendenz:** Ein Balken pro Story zeigt die Stimmen nach Ausrichtung ihrer
Quelle. Er divergiert von der Mitte aus: links wächst nach links, rechts nach rechts, die
Mitte-Stimmen teilen sich auf beide Hälften. Bewusst ohne Parteifarben; die Position zeigt die
Richtung, die Deckkraft den Abstand zur Mitte. **Tendenz links/rechts** erscheint ab 3 Stimmen
mit Richtung, wenn mindestens ⅔ davon auf einer Seite liegen (`LeanDistribution`, vorläufige
Werte). Bewusst nicht «Blindspot»: Eine Schieflage kann Schweigen der einen Seite sein, aber
ebenso auffällig viel Berichterstattung der anderen. Sie hängt auch von der Quellenauswahl ab.

**Trend:** Eine Story ist im Trend, wenn neue Stimmen dazukommen: Quellen, deren erster
eigener Artikel in der Story in den letzten 3 Stunden erschien (Kopien und Nachträge bereits
beteiligter Quellen zählen nicht). Ab 2 neuen Stimmen steht «▲ +N in 3 h» bei der Story; die
Sortierung «Im Trend» stellt diese Stories nach oben. Bei einem Datumsbereich in der
Vergangenheit sind beide ausgeblendet. Werte in `Trend` (vorläufig).

**Standard der Übersicht:** letzte 6 Stunden, mindestens 3 Stimmen.

**Sprachanalyse (Stufe 1):** Jeder Artikel wird nach Regeln aus
`backend/src/main/resources/language-rules.yml` bewertet: **Clickbait** (Neugier-Wendungen,
Reizwörter, Ausrufezeichen, Frage als Titel, Zahl am Anfang), **Tonalität** (wertende Wörter,
Meinungsmarker, Ironie-Anführungszeichen: sachlich · gefärbt · wertend) und **Kampfbegriffe**
mit Richtung («Asylanten» rechts codiert, «Geflüchtete» links codiert). Jede Bewertung hat eine
Begründung (Tooltip im Detail). Die Statusseite zeigt die Anteile pro Quelle über 7 Tage.
Regeln gibt es für Deutsch, Englisch und Spanisch; andere Sprachen bleiben «nicht bewertet».
**Feintunen:** Regeldatei ändern und deployen; der Job (`ScoringService`) erkennt die neue
Version am Fingerabdruck der Datei und bewertet alle Artikel neu (reine Textsuche, ohne
Ollama, 60’000 Artikel in wenigen Sekunden). Grenzen: nur Titel und Teaser, kein Verständnis
von Zitaten oder Ironie; aussagekräftig im Vergleich der Quellen, nicht beim einzelnen Artikel.
Bewertet wird immer das Original, nie die Übersetzung.

**Story-Detail:** Das Aktuellste zuerst: Eine Gruppe pro Quelle, geordnet nach ihrem neuesten
Artikel (Erscheinungszeit laut Feed, ersatzweise Abrufzeit). Sichtbar ist der neueste Artikel
der Quelle, ältere sind eingeklappt («+ 5 weitere Artikel von Infobae»). Wer zuerst berichtet
hat, zeigt die Markierung «zuerst». Übernahmen tragen «gleicher Titel wie …». Die Filter
zeigen nur, was in der Story vorkommt, mit Anzahl Artikel. Angekreuzt heisst «nur diese»;
innerhalb eines Merkmals gilt oder, zwischen Quelle, Sprache und Land und. Ein **Klick auf
einen Abschnitt des Verteilungsbalkens** zeigt nur Quellen dieser Ausrichtung, ein zweiter
Klick hebt das auf. Die Auswahl steht in der URL (z.B. `/stories/42?land=CH&richtung=mitte-links`).

**Zeitraum:** entweder «die letzten N Stunden» oder ein Datumsbereich (Schweizer Zeit,
«bis» einschliesslich). Eine Story zählt, wenn sich ihr Zeitraum mit dem gewählten
überschneidet. Alle Filter stehen in der URL und lassen sich als Lesezeichen speichern.

**Übersetzung:** Im Story-Detail hat jeder Artikel Knöpfe **DE · EN · ES** (die eigene
Sprache fehlt). Ein Klick übersetzt Titel und Teaser dieses einen Artikels über DeepL;
«Original» schaltet zurück. Nichts wird automatisch übersetzt. Jede Übersetzung wird in
`article_translation` gespeichert und danach nicht mehr beim Anbieter angefragt.
Den Verbrauch des DeepL-Kontingents zeigt die Statusseite.

- Einschalten: `DEEPL_API_KEY` in `.env` setzen (auf dem NUC: `/opt/blickwinkel/.env`),
  danach neu deployen bzw. neu starten. Ohne Schlüssel erscheinen keine Knöpfe.
- Gratis-Schlüssel enden auf `:fx` und laufen automatisch über `api-free.deepl.com`.
- Der Anbieter steckt hinter `TranslationClient`; ein lokales LLM wäre eine weitere
  Implementierung.
- Bewertungen (z.B. Clickbait) laufen immer auf dem Original, nie auf der Übersetzung.

**Gutachter (Sprachanalyse):** Wer Clickbait, Tonalität usw. beurteilt, steckt hinter dem
Interface `ArticleJudge` (Strategie-Pattern). Ergebnisse stehen in `article_score`, eine Zeile
pro Artikel und Gutachter (`judge`).

| Gutachter | Clickbait | Tonalität | Objektivität 1–5 | Meinung als Nachricht | Einseitig | Kampfbegriffe | Kosten |
|---|---|---|---|---|---|---|---|
| `regeln` (Standard, `language-rules.yml`) | ✓ | ✓ | – | – | – | ✓ | gratis, alle Artikel |
| `anthropic` (Claude Haiku 5.5) | ✓ | ✓ | ✓ | ✓ | ✓ | – | pro Artikel, nur Probelauf |

- Die Regeln laufen automatisch für alle Artikel (DE/EN/ES). Angezeigt werden vorerst nur sie.
- Claude läuft nur von Hand unter **Status → Gutachter**: ein Probelauf bewertet 50 Artikel aus
  Stories mit ≥ 3 Stimmen der letzten 24 h, zeigt beide Urteile nebeneinander (Abweichungen
  markiert), Tokens, Kosten und eine Hochrechnung pro Monat. Jeder Lauf steht in `judge_run`.
- Einschalten: `ANTHROPIC_API_KEY` in `.env`, neu starten. Modell, Effort und Preise unter
  `blickwinkel.llm.anthropic`, Anbieter und Artikel pro Anfrage unter `blickwinkel.judge`.

**Sprachmodell-Anbieter:** Gutachter und Kategorisierer sprechen nicht direkt mit einer API,
sondern mit dem Interface `LlmClient` (Prompt und JSON-Schema rein, JSON und Verbrauch raus).
Umgesetzt ist `AnthropicClient`; ein weiterer Anbieter (OpenAI, Gemini, Mistral …) ist eine
weitere Klasse plus Konfiguration unter `blickwinkel.llm`. Wer welchen nutzt, steht in
`blickwinkel.judge.provider` und `blickwinkel.categorizer.provider`.

**Übersicht:** Laschen oben: **«Im Trend»** ist die Startseite und zeigt nur Stories mit
mindestens zwei neuen Stimmen in den letzten 3 Stunden (ist gerade wenig los, steht das so da,
statt aufzufüllen). Dann eine Lasche pro Rubrik und «Alle». Dazu der Filter **Region**
(Schweiz, Deutschland/Österreich, übriges Europa, USA, Lateinamerika, Asien): Stories, an denen
mindestens eine Quelle aus der Region beteiligt ist, mit allen ihren Stimmen (`?region=ch`).
Im Datumsbereich gibt es keinen Trend; dort gilt «Alle».

**Rubriken:** Jede Story mit mindestens 2 Stimmen bekommt alle 15 Minuten eine Rubrik
(Politik, Wirtschaft, Gesellschaft, Sport, Kultur, Wissenschaft/Technik, Unglück/Verbrechen,
Vermischtes) und die Angabe, ob sie sensibel ist (Tod, Unglück mit Opfern, Gewalttat aus Sicht
der Opfer). Dafür gehen bis zu 4 Titel aus verschiedenen Quellen an das Modell (Interface
`StoryCategorizer`, Umsetzung `LlmCategorizer`); wächst eine Story auf das Doppelte, wird sie
neu eingeordnet. Gespeichert in `story_category`, Kosten in `judge_run` (`judge = 'kategorien'`).

- Übersicht: Rubrik als Label und als Lasche (`?rubrik=politik`).
- Die Sprachanalyse erscheint nur bei Politik, Wirtschaft, Gesellschaft, Wissenschaft und
  Unglück, und nie bei sensiblen Stories (`blickwinkel.categorizer.judged-rubrics`). Bei Sport
  gehört emotionale Sprache zum Genre, bei Trauerfällen wirkt ein Badge pietätlos. Auch die
  Sprachstatistik auf der Statusseite zählt nur diese Stories.
- Ohne API-Schlüssel gibt es keine Rubriken, und alles bleibt wie vorher.

**Titel in der Übersicht:** Das Feld «Titel» bei den Filtern zeigt alle Story-Titel in einer
Sprache (`?titel=de`). Titel, die schon in dieser Sprache sind, bleiben unberührt; das Original
steht im Tooltip, die Suche läuft weiter auf dem Original. Übersetzt wird gebündelt (bis 50
Titel pro Anfrage, nach Ausgangssprache getrennt) und in `title_translation` gespeichert,
getrennt vom Story-Detail, weil dort Titel und Teaser zusammen übersetzt werden. Schlägt der
Anbieter fehl, bleibt der Rest im Original und über der Liste steht eine Meldung.

**htmx:** Filter laden nur die Liste neu. Der Controller erkennt htmx am Header
`HX-Request` und rendert dann nur das Thymeleaf-Fragment statt der ganzen Seite.
Die Abfragen liegen in `StoryQueryService` und werden auch von der REST-API benutzt.

Zugang von aussen über Cloudflare Tunnel mit Cloudflare Access (Login), die App selbst hat
keinen Login. Sie lauscht nur auf `127.0.0.1:8080` und wertet die `X-Forwarded-*`-Header aus
(`server.forward-headers-strategy`), damit Weiterleitungen bei https bleiben.

**Mac-Hinweis:** Ollama in Docker läuft auf dem Mac ohne GPU. Für Embeddings
reicht das, schneller ist die native Ollama-App. Dann den `ollama`-Service in
`compose.yaml` weglassen und `ollama pull bge-m3` lokal ausführen; die
`base-url` bleibt `http://localhost:11434`.

## Deployment auf den NUC

Push auf `main` → Self-hosted Runner auf dem NUC → `docker compose --profile app up -d --build`.
Workflow: `.github/workflows/deploy.yml`. Auf dem NUC braucht es nur Docker,
gebaut wird im Container (`Dockerfile`, mehrstufig).

**Einmalig einrichten:**

1. Env-Datei fest auf dem NUC ablegen (überlebt jedes Deployment):
   ```bash
   sudo mkdir -p /opt/blickwinkel
   sudo cp .env.example /opt/blickwinkel/.env     # Passwort setzen!
   sudo chown <runner-user> /opt/blickwinkel/.env
   sudo chmod 600 /opt/blickwinkel/.env
   ```
2. Runner registrieren: GitHub → Repo → Settings → Actions → Runners →
   *New self-hosted runner* (Linux, x64). Die dort angezeigten Befehle ausführen,
   bei `config.sh` das Label **`nuc`** ergänzen.
3. Runner als Dienst starten (`sudo ./svc.sh install && sudo ./svc.sh start`).
4. Der Runner-User muss Docker benutzen dürfen: `sudo usermod -aG docker <runner-user>`.
   Hinweis: Die Docker-Gruppe ist faktisch root-gleich.

**Sicherheit:** Der Workflow löst nur bei `push` auf `main` und manuell aus.
Solange ein Self-hosted Runner dranhängt, nie `pull_request` ergänzen.
Das ist besonders wichtig, falls das Repo später öffentlich wird.

**Ports:** Postgres, Ollama und die App sind nur auf `127.0.0.1` gebunden. Von aussen
kommt man nur über den Cloudflare Tunnel an die App, offene Ports gibt es keine.

## Clustering

Inkrementell, je Artikel in zeitlicher Reihenfolge:

1. Ähnlichste Story im Zeitfenster (±48 h um den Artikelzeitpunkt) per
   Cosine-Distanz `<=>` suchen.
2. Ähnlichkeit ≥ Schwellwert (0.70, kalibriert mit echten Daten) → zuordnen, Centroid als laufender
   Mittelwert nachführen.
3. Sonst neue Story.
4. Übernahmen der Story nachführen (`copy_of`, siehe «Stimmen statt Masse» unter UI).

Bewusst **ohne HNSW-Index**: Das Zeitfenster hält die Kandidaten klein, und eine
exakte Suche ist reproduzierbar. Gleiche Daten ergeben gleiche Stories.

**Tuning:** Der Schwellwert ist der wichtigste Regler. Zu tief, und Stories fressen
verwandte Themen (Drift des Centroids). Zu hoch, und dasselbe Ereignis zerfällt
in mehrere Stories. Am besten nach einem Tag Daten mit
`select similarity from article where similarity < 1 order by similarity` die
Verteilung anschauen.

## Quellen

`backend/src/main/resources/sources.yml`. Beim Start werden neue Codes und Feeds
angelegt, bestehende aktualisiert und entfernte deaktiviert (nicht gelöscht).

- Eine **Quelle** ist eine Redaktion, sie kann mehrere **Feeds** haben (`feed-urls`),
  z.B. World und Startseite. Doppelte Artikel werden über die URL erkannt.
- Meinungsseiten als eigene Quelle mit `section: OPINION` führen.
- `camp` ist für dein eigenes Lager-Tag reserviert.
- **Einordnung** pro Quelle (alles optional, Werte im Kopf von `sources.yml`):
  `ownership` (privat, oeffentlich, staatlich, parteien), `lean` (links … rechts oder
  keine), `lean-source` (allsides oder eigene), `note` und `owner` (Besitzer, z.B. «TX Group (Tamedia)»). Das UI zeigt bei jeder Quelle
  das Land, ein Zeichen für die Finanzierung (◐ öffentlich, 🏛 Staat, 🗳 Parteigeld) und
  die Ausrichtung als Punkt auf einer neutralen Skala; der Rest steht im Tooltip.
  Für US- und GB-Quellen stammt die Ausrichtung von AllSides, sonst ist es eine eigene
  Einschätzung. Für die Schweiz und Lateinamerika gibt es keine neutrale Bewertungsquelle.
- Ungültige Einträge (doppelter Code, Quelle ohne Feed, URL bei zwei Quellen)
  brechen den Start mit klarer Meldung ab.

Fehler stehen pro Feed im Log und in `source_feed.last_error`.

## SQL und pgvector

Alle Statements stehen als Text-Blöcke (`static final String`) oben in der
jeweiligen Klasse. Was an die DB geht, steht wortwörtlich im Code.

pgvector ohne Zusatzbibliothek: Vektoren gehen als Text `[0.1,0.2,...]` mit
`cast(:v as vector)` hinein und als `::text` heraus (`db/VectorText`).
Postgres-Enums werden als String-Literal (`status = 'NEW'`) oder mit
`cast(:section as source_section)` geschrieben.

## Tests

`mvn test` (in `backend/`): UrlNormalizer, Vektor-Textformat, Centroid-Mathematik,
Validierung von sources.yml. Integrationstests mit Testcontainers sind der nächste
sinnvolle Schritt.

**CI:** Jeder Pull Request wird auf einem GitHub-eigenen Runner gebaut und getestet
(`.github/workflows/ci.yml`), inklusive Prüfung der Compose-Datei. Der NUC ist daran
nicht beteiligt; deployt wird erst beim Merge auf `main`.
