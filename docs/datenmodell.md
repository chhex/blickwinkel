# Datenmodell und Entity-Lebenszyklen

Stand: 2.11.2026 (mehrere Feeds pro Quelle, Migration V2). Dieses Dokument beschreibt

- **Ist:** was der Code heute tatsächlich tut, inklusive impliziter Übergänge und Lücken
- **Soll:** einen **Vorschlag** für saubere Lebenszyklen, zur Diskussion. Nichts davon ist umgesetzt.

---

## 1. Datenmodell (Ist)

```mermaid
erDiagram
    source ||--|{ source_feed : "hat"
    source ||--o{ article : "liefert"
    source_feed |o--o{ article : "brachte zuerst"
    story |o--o{ article : "bündelt"
    article ||--o| article_score : "Sprachanalyse"

    article_score {
        bigint article_id PK, FK
        text rules_version "Fingerabdruck von language-rules.yml"
        boolean supported "false: keine Regeln für die Sprache"
        text clickbait_level "KEIN, LEICHT, CLICKBAIT"
        text tone_level "SACHLICH, GEFAERBT, WERTEND"
        int framing_left "Kampfbegriffe links codiert"
        int framing_right "Kampfbegriffe rechts codiert"
        text reasons "Begründung, eine pro Zeile"
    }

    source {
        bigint id PK
        text code UK "fachlicher Schlüssel aus sources.yml"
        text name
        char country "CH, DE, ..."
        char language "de, fr, ..."
        source_section section "NEWS oder OPINION"
        text camp "eigenes Lager-Tag, optional"
        source_ownership ownership "PRIVAT, OEFFENTLICH, STAATLICH, PARTEIEN"
        source_lean lean "LINKS bis RECHTS, KEINE; null = nicht eingeordnet"
        text lean_source "ALLSIDES oder EIGENE"
        text note "Freitext für den Tooltip"
        text owner "Besitzer, z.B. TX Group (Tamedia)"
        boolean active
    }

    source_feed {
        bigint id PK
        bigint source_id FK
        text url UK
        boolean active
        timestamptz last_fetched_at
        text last_error
    }

    article {
        bigint id PK
        bigint source_id FK
        bigint feed_id FK "Feed, der den Artikel zuerst lieferte"
        bigint story_id FK "null bis geclustert"
        bigint copy_of FK "Übernahme: früherer Artikel einer anderen Quelle mit fast gleichem Titel"
        text url
        char url_hash UK "SHA-256 der normalisierten URL"
        text title
        text teaser
        timestamptz published_at "aus dem Feed, kann fehlen"
        timestamptz fetched_at
        char language
        vector embedding "1024 Dimensionen, null bis eingebettet"
        real similarity "zum Story-Centroid beim Zuordnen"
        article_status status "NEW, EMBEDDED, CLUSTERED, FAILED"
        text error
    }

    story {
        bigint id PK
        vector centroid "Mittelwert der Artikel-Vektoren"
        integer article_count
        timestamptz first_seen_at
        timestamptz last_seen_at
    }
```

**Quelle und Feed:** Eine Quelle ist eine Redaktion, ein Feed nur ein Zugang (z.B. World
und Startseite). Steht derselbe Artikel in zwei Feeds derselben Quelle, wird er über
`url_hash` erkannt und nur einmal gespeichert; `feed_id` zeigt auf den Feed, der ihn zuerst
lieferte.

**Artikelzeit:** Überall, wo der Lebenszyklus mit Zeit rechnet, gilt
`coalesce(published_at, fetched_at)`. Fehlt das Publikationsdatum, zählt der Abrufzeitpunkt.

---

## 2. Event-Katalog (Ist)

Alle Zustandsänderungen entstehen durch diese Events. Es gibt keine Benutzeraktionen
und keine externen Trigger.

| # | Event | Auslöser | Takt | Betroffene Entität |
|---|---|---|---|---|
| E1 | `SourceSync.run` | App-Start | einmal | `source`, `source_feed` |
| E2 | `IngestService.ingestAll` | Scheduler | 20 Min. nach Ende des letzten Laufs, erster Lauf 10 s nach Start | `source_feed`, `article` |
| E3 | `EmbeddingService.embedPending` | Scheduler | 1 Min. nach Ende, erster Lauf nach 20 s | `article` |
| E4 | `ClusteringService.clusterPending` | Scheduler | 1 Min. nach Ende, erster Lauf nach 30 s | `article`, `story` |
| T1 | Zeitablauf 48 h | keiner, rein implizit | – | `story` |

Zwei Eigenschaften, die für die Lebenszyklen wichtig sind:

- **`fixedDelay`:** Das Intervall zählt ab dem *Ende* des letzten Laufs. Ein Job überholt sich nie selbst.
- **Ein einziger Scheduler-Thread:** Spring Boot hat standardmässig einen Pool der Grösse 1.
  E2, E3 und E4 laufen deshalb **nie gleichzeitig**, sondern nacheinander. Das schliesst
  Wettläufe zwischen den Jobs aus. Die Kehrseite: Ein langsamer Ingest (27 Feeds mit je bis
  zu 20 s Timeout) verzögert Embedding und Clustering.

---

## 3. Lebenszyklen (Ist)

### 3.1 `source` und `source_feed`

Bei der Quelle ist nur `active` modelliert, gesteuert allein durch sources.yml.

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : E1, Code neu in sources.yml
    ACTIVE --> INACTIVE : E1, Code aus sources.yml entfernt
    INACTIVE --> ACTIVE : E1, Code wieder in sources.yml
```

Der Feed hat denselben Zustand, dazu den Status des letzten Abrufs. Abgerufen werden nur
aktive Feeds aktiver Quellen.

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : E1, URL neu in sources.yml
    ACTIVE --> ACTIVE : E2, Abruf ok, last_fetched_at gesetzt, last_error geleert
    ACTIVE --> ACTIVE : E2, Abruf fehlgeschlagen, last_error gesetzt
    ACTIVE --> INACTIVE : E1, URL aus sources.yml entfernt
    INACTIVE --> ACTIVE : E1, URL wieder in sources.yml
```

E1 prüft sources.yml vorher und bricht den Start ab bei doppeltem Code, einer Quelle ohne
Feeds oder einer URL, die bei zwei Quellen steht. Wandert eine URL in der YAML zu einer
anderen Quelle, zieht der Feed mit um.

**Lücken:**
- Gesundheit (`last_error`) wird protokolliert, hat aber keine Konsequenz: Ein dauerhaft kaputter Feed wird weiterhin alle 20 Minuten abgerufen.
- Es gibt keine Unterscheidung zwischen «einmal ausgefallen» und «seit Tagen tot».
- Wird ein Code umbenannt, entsteht eine neue Quelle, und die bisherigen Artikel bleiben bei der alten (deaktivierten).

### 3.2 `article`

Der einzige explizite Lebenszyklus. Er ist die Pipeline.

```mermaid
stateDiagram-v2
    [*] --> NEW : E2, neue url_hash
    NEW --> NEW : E3, Ollama-Fehler, ganzer Batch bleibt, nächster Lauf
    NEW --> EMBEDDED : E3, Vektor gespeichert
    EMBEDDED --> CLUSTERED : E4, story_id und similarity gesetzt
    CLUSTERED --> [*]
    FAILED --> [*]

    note right of FAILED
        Im Enum definiert,
        wird aber nie gesetzt
    end note
```

| Übergang | Event | Was sich ändert |
|---|---|---|
| → NEW | E2 | Zeile angelegt. Bekannte URL: kein Übergang (`on conflict do nothing`) |
| NEW → EMBEDDED | E3 | `embedding` |
| NEW → NEW | E3 | nichts, Fehler wird nur geloggt |
| EMBEDDED → CLUSTERED | E4 | `story_id`, `similarity`; danach `copy_of` aller Artikel der Story nachgeführt |

**Lücken:**
- **Giftpille in E3:** Scheitert ein Batch wegen eines bestimmten Artikels, scheitert er bei jedem Lauf erneut. Die ganze Pipeline steht.
- **Giftpille in E4:** Eine Exception bricht die Schleife ab. Derselbe Artikel ist beim nächsten Lauf wieder der erste.
- `CLUSTERED` ist endgültig: Es gibt keinen Weg, einen Artikel neu zu clustern (etwa nach Änderung des Schwellwerts), ausser per SQL.

### 3.3 `story`

Keine Statusspalte. Die Zustände ergeben sich nur aus den Zeitstempeln und sind **abgeleitet**.

```mermaid
stateDiagram-v2
    [*] --> OFFEN : E4, kein Kandidat mit Ähnlichkeit ab 0.70
    OFFEN --> OFFEN : E4, Artikel zugeordnet, Centroid, Zähler und Zeitraum nachgeführt
    OFFEN --> RUHEND : T1, 48 h kein passender Artikel
    RUHEND --> OFFEN : E4, nachträglich eingetroffener Artikel mit alter Artikelzeit

    note right of RUHEND
        Kein Event, keine Spalte.
        Nur daran erkennbar, dass
        last_seen_at weit zurückliegt
    end note
```

**Warum «ruhend» und nicht «geschlossen»:** Kandidat ist jede Story, deren Zeitraum das
Fenster ±48 h um die *Artikelzeit* überlappt, nicht um *jetzt*. Ein Artikel, der heute mit
einem Publikationsdatum von vor drei Tagen eintrifft, kann eine scheinbar abgeschlossene Story
wiederbeleben. Fachlich ist das sogar richtig, macht den Zustand einer Story aber nie endgültig.

**Lücken:**
- Nachgelagerte Auswertungen (Scoring, Bias-Statistik) wissen nicht, wann eine Story «fertig» ist und sich nicht mehr ändert.
- Der Centroid kann über die Zeit wandern (Drift) und verwandte, aber andere Ereignisse einsammeln.

---

## 4. Soll-Vorschlag (zur Diskussion)

Leitidee: **Jeder Zustand ist explizit gespeichert, und jeder Übergang hat genau ein Event.**
Implizite Zustände werden zu Spalten, Endlos-Schleifen zu begrenzten Wiederholungen.

### 4.1 Zusätzliche Events

| # | Event | Takt | Zweck |
|---|---|---|---|
| E5 | `StoryCloser.closeStale` | stündlich | `OPEN → CLOSED` für Stories ohne Aktivität |
| E6 | Requeue | manuell (SQL oder Admin-Endpoint) | `FAILED → NEW`, etwa nach Modellwechsel |

E2 bekommt einen **Backoff** für kranke Feeds (siehe 4.2).

### 4.2 `source_feed` (Gesundheit pro Feed)

Neue Spalten in `source_feed`: `health` (Enum), `consecutive_failures` (int). Seit V2 gehört die
Gesundheit zum Feed, nicht zur Quelle: Bei der NYT kann der World-Feed ausfallen, während
der Startseiten-Feed läuft.

```mermaid
stateDiagram-v2
    [*] --> HEALTHY : E1, URL neu
    HEALTHY --> FAILING : E2, Abruf fehlgeschlagen
    FAILING --> FAILING : E2, weiterer Fehler, Zähler plus 1
    FAILING --> HEALTHY : E2, Abruf ok, Zähler 0
    FAILING --> SUSPENDED : E2, 10 Fehler in Folge
    SUSPENDED --> HEALTHY : E2, Abruf ok
    SUSPENDED --> SUSPENDED : E2, weiterer Fehler

    HEALTHY --> INACTIVE : E1, aus YAML entfernt
    FAILING --> INACTIVE : E1, aus YAML entfernt
    SUSPENDED --> INACTIVE : E1, aus YAML entfernt
    INACTIVE --> HEALTHY : E1, wieder in YAML

    note right of SUSPENDED
        E2 fragt nur noch
        alle 6 h statt alle 20 Min. ab
    end note
```

`INACTIVE` bleibt eine bewusste, manuelle Entscheidung (YAML). `SUSPENDED` ist automatisch
und heilt sich selbst, sobald der Feed wieder antwortet.

### 4.3 `article`

Neue Spalten: `attempts` (int), `last_attempt_at` (timestamptz). `error` existiert schon.

```mermaid
stateDiagram-v2
    [*] --> NEW : E2
    NEW --> NEW : E3, Ollama nicht erreichbar, zählt nicht als Versuch
    NEW --> EMBEDDED : E3, ok
    NEW --> FAILED : E3, artikelspezifischer Fehler, 3 Versuche erreicht
    EMBEDDED --> CLUSTERED : E4, ok
    EMBEDDED --> FAILED : E4, Exception bei diesem Artikel
    FAILED --> NEW : E6, manuell neu einreihen
    CLUSTERED --> SCORED : Scoring-Service, später
    SCORED --> [*]
```

Die wichtige Unterscheidung in E3:

- **Infrastrukturfehler** (Ollama down, Timeout): kein Versuch zählt, der Artikel bleibt `NEW`. Das Problem liegt nicht beim Artikel.
- **Artikelfehler** (HTTP 4xx): Der Batch wird in Einzel-Requests aufgeteilt, um den schuldigen Artikel zu finden. Nur dieser wird gezählt und nach 3 Versuchen `FAILED`. Die anderen laufen weiter.

In E4 bekommt jeder Artikel ein eigenes `try/catch`. Ein Fehler setzt `FAILED`, statt die Schleife abzubrechen.

`SCORED` gehört nicht zu diesem Service. Das Enum muss den Zustand aber kennen, damit der
Quarkus-Service ihn setzen kann.

### 4.4 `story`

Neue Spalten: `status` (`OPEN`, `CLOSED`), `closed_at` (timestamptz).

```mermaid
stateDiagram-v2
    [*] --> OPEN : E4, neue Story
    OPEN --> OPEN : E4, Artikel zugeordnet
    OPEN --> CLOSED : E5, last_seen_at älter als 48 h
    CLOSED --> [*]

    note right of CLOSED
        Endgültig. E4 sucht nur noch
        in OPEN-Stories. Beim Schliessen
        kann der Centroid exakt aus allen
        Artikeln neu berechnet werden
    end note
```

**Gewinn:**
- Nachgelagerte Auswertungen können sich auf `CLOSED` verlassen: Diese Stories ändern sich nie mehr.
- Die Kandidatenmenge für E4 bleibt klein, auch nach Monaten.
- «Wann ist eine Story fertig?» wird beantwortbar, statt aus Zeitstempeln geraten.

**Preis:** Ein Artikel, der nach dem Schliessen mit altem Datum eintrifft, eröffnet eine neue
Story, statt sich der alten anzuschliessen.

---

## 5. Offene Entscheidungen

| Frage | Vorschlag | Alternative |
|---|---|---|
| Wird eine Story endgültig geschlossen? | ja, nach 48 h ohne Aktivität (E5) | wie heute, nur implizit ruhend |
| Spät eintreffende Artikel bei geschlossener Story | neue Story | geschlossene Story wieder öffnen |
| Wie oft wird ein fehlerhafter Artikel wiederholt? | 3 Versuche | 1 (sofort `FAILED`) oder 5 |
| Ab wann ist eine Quelle `SUSPENDED`? | 10 Fehler in Folge (etwa 3 h) | 24 h ohne Erfolg, zeitbasiert |
| Abfrageintervall im Zustand `SUSPENDED` | 6 h | 1 h oder gar nicht, nur manuell |
| Neu-Clustern nach Schwellwert-Änderung | manuell per SQL | eigenes Event mit Zurücksetzen auf `EMBEDDED` |
| Eigener Thread-Pool für die Jobs? | nein, sequenziell ist einfacher und wettlauffrei | Pool, damit ein langsamer Ingest nicht bremst |
