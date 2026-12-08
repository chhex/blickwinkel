# Konzept: Einordnung der Quellen objektivieren

Stand: Dezember 2026 · Status: Idee, noch nicht umgesetzt

## Ausgangslage

Heute ist die Ausrichtung jeder Quelle (`lean` in `sources.yml`) eine **eigene Einschätzung**,
begründet, aber nicht gemessen. Für ein privates Werkzeug genügt das. Sobald Blickwinkel
öffentlich ernst genommen werden will, ist das der angreifbarste Punkt: «Wer sagt, dass die
NZZ Mitte ist?» Eine Einordnung, die selbst als tendenziös gilt, entwertet alles, was darauf
aufbaut (Verteilungsbalken, Tendenz-Hinweis, Filter nach Richtung).

Ziel: Die Einordnung **ableiten statt behaupten**, nachvollziehbar und überprüfbar, nach dem
Vorbild von Smartvote.

## Grundidee: Smartvote für Medien

Smartvote ordnet Kandidierende nicht nach Etiketten ein, sondern nach ihren Antworten auf
konkrete Sachfragen. Übertragen auf Medien:

| Smartvote | Blickwinkel |
|---|---|
| Sachfrage | eine Sachfrage mit klaren Lagern (CH: eine eidgenössische Vorlage) |
| Antwort der Kandidierenden | Haltung des Mediums zur Frage: pro, contra, ausgewogen |
| Positionen der Parteien | Parolen bzw. Positionen der Parteien zur selben Frage |
| Smartmap / Smartspider | Karte der Medien im selben Raum wie die Parteien |

Ein Medium wird dort platziert, wo die Parteien mit ähnlichem Antwortmuster liegen.
Ergebnis ist eine **Position in mehreren Dimensionen** (mindestens wirtschaftlich links–rechts
und gesellschaftlich liberal–konservativ), nicht ein einzelnes Etikett.

Vorteile:

- **Nachvollziehbar:** «Bei 34 Abstimmungen am nächsten bei FDP und GLP» ist überprüfbar.
- **Mehrdimensional:** wirtschaftsliberal und gesellschaftlich progressiv ist darstellbar.
- **Zeitverlauf:** Verschiebungen werden sichtbar, etwa nach einem Besitzerwechsel.

## Schweiz: Volksabstimmungen als Sachfragen

Die Schweiz ist der Idealfall, weil mehrmals pro Jahr über konkrete Vorlagen abgestimmt wird.

**Vorhandene Grundlagen:**

- **fög / Universität Zürich, Abstimmungsmonitor** (seit 2013): Resonanz und Tonalität der
  Berichterstattung pro Medium vor jeder eidgenössischen Abstimmung.
- **fög, Jahrbuch Qualität der Medien 2023, Studie 3:** «Unabhängigkeit und politische
  Positionierung der Medien bei Volksabstimmungen» (Auswertung über viele Abstimmungen).
- **Swissvotes / Année Politique Suisse, Universität Bern:** frei verfügbarer Datensatz aller
  Vorlagen mit Parolen von Parteien und Verbänden.

**Eigene Messung mit Blickwinkel:** Vor jeder Abstimmung bewertet ein Gutachter (Strategie
`ArticleJudge`, Sprachmodell) jeden Artikel zu einer Vorlage: Haltung pro, contra oder
ausgewogen. Über die Stories ist die Zuordnung Artikel → Vorlage bereits weitgehend gegeben.
Nach einigen Abstimmungen ergibt das eine eigene Position pro Quelle, die gegen die fög-Werte
geprüft wird. Stimmen beide überein, ist das das stärkste Argument für die Methode.

**Grenzen:**

- Wenige Abstimmungen pro Jahr: Es braucht einige Jahre Daten oder den Rückgriff auf fög.
- Tonalität ist nicht gleich redaktionelle Linie; auch die Themenauswahl ist eine Haltung
  (misst Blickwinkel über die Stimmen pro Story bereits).
- SRF/RTS unterstehen dem Gebot der Ausgewogenheit: Bei ihnen ist eine Abweichung von der
  Mitte selbst der Befund, nicht eine «Ausrichtung».

## Weltweit: dieselbe Methode, andere Sachfragen

Volksabstimmungen gibt es fast nur in der Schweiz. Die Idee lässt sich aber verallgemeinern:
**Man braucht pro Land eine Liste umstrittener Sachfragen, zu denen die Positionen der Parteien
bekannt sind.** Dafür gibt es mehrere Quellen, in absteigender Güte:

1. **Wahlhilfen nach Smartvote-Art (Voting Advice Applications):** Viele Länder haben eine,
   z.B. Wahl-O-Mat (DE), Kieskompas (NL) und ähnliche. Deren Thesen sind genau die
   gesuchten Sachfragen, und die Parteiantworten sind veröffentlicht. Die Haltung der Medien
   zu diesen Thesen misst der Gutachter aus der laufenden Berichterstattung.
2. **Parlamentsabstimmungen zu umstrittenen Gesetzen:** Wo Abstimmungsverhalten der
   Fraktionen öffentlich ist (Bundestag, Cortes, US-Kongress), ist jedes umstrittene Gesetz
   eine Sachfrage mit bekannten Lagern.
3. **Wissenschaftliche Parteipositionen:** Datensätze wie das Manifesto Project
   (Wahlprogramme, viele Länder) oder Expertenbefragungen zu Parteipositionen liefern die
   Parteiseite, wenn es keine Wahlhilfe gibt.
4. **Externe Medien-Ratings als Rückfall:** Wo nichts davon praktikabel ist (z.B. einzelne
   ausländische Quellen ohne genug Berichterstattung zu Inlandsthemen), bleibt eine externe
   Einstufung, z.B. von Bias-Rating-Diensten oder publikumsbasierten Studien (wo steht das
   Publikum eines Mediums politisch). Immer **mit Quellenangabe** und als «extern» markiert.

**Vergleichbarkeit über Länder:** Links–rechts ist nicht überall dasselbe (die Mitte in den USA
ist nicht die Mitte in der Schweiz). Deshalb:

- Positionen **innerhalb eines Landes** bestimmen, relativ zu dessen Parteien.
- Länderübergreifend nur grob vergleichen, über Parteifamilien (sozialdemokratisch, liberal,
  konservativ, nationalkonservativ …), nicht über absolute Werte.
- Auslandsmedien in einer Schweizer Story bleiben so lesbar: «The Guardian: im britischen
  Spektrum mitte-links».

## Was sich am Datenmodell ändern würde

- `source.lean` bleibt als **Zusammenfassung** für Balken und Filter, wird aber abgeleitet.
- Neu pro Quelle: Position je Dimension, **Herkunft** (eigene Messung, fög, extern,
  eigene Einschätzung), **Datenbasis** (z.B. «34 Abstimmungen, 2023–2026») und **Stand**.
- Neu: Sachfragen (Vorlage/These/Gesetz) mit Parteipositionen und der gemessenen Haltung
  pro Quelle; daraus die Platzierung.

## Schritte

1. **Transparenz sofort:** Jede Einordnung zeigt ihre Herkunft und ihren Stand, heute
   «eigene Einschätzung, 11/2026». Wenig Aufwand, sofort ehrlicher.
2. **Swissvotes-Parolen importieren** als Grundlage für die Parteipositionen.
3. **Abstimmungs-Gutachter** für die kommenden Vorlagen, um eigene Daten zu sammeln; mit
   fög-Werten vergleichen.
4. **Medien-Karte à la Smartvote** auf der Statusseite, sobald genug Daten da sind.
5. **Ein zweites Land** (z.B. Deutschland mit Wahl-O-Mat-Thesen) als Test, ob die Methode
   ausserhalb der Schweiz trägt.

## Mögliche Partner

- **fög, Universität Zürich:** liefert die Referenzwerte; Blickwinkel könnte umgekehrt ihre
  Forschung im Alltag sichtbar machen.
- **Année Politique Suisse / Swissvotes, Universität Bern:** Daten zu Vorlagen und Parolen.
- **Smartvote (Politools):** Methode und Erfahrung mit Positionierung im politischen Raum.
