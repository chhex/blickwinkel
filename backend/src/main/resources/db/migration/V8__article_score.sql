-- Sprachanalyse, Stufe 1 (ScoringService, Regeln in language-rules.yml).
-- Eine Zeile pro Artikel. rules_version ist ein Fingerabdruck der Regeldatei: Ändert sie sich,
-- bewertet der Job alle Artikel neu. supported = false: keine Regeln für die Sprache
-- (z.B. Französisch), die Werte bleiben leer und gelten als «nicht bewertet».
create table article_score (
    article_id       bigint      primary key references article (id) on delete cascade,
    rules_version    text        not null,
    supported        boolean     not null,
    clickbait_points int,
    clickbait_level  text        check (clickbait_level in ('KEIN', 'LEICHT', 'CLICKBAIT')),
    tone_points      int,
    tone_level       text        check (tone_level in ('SACHLICH', 'GEFAERBT', 'WERTEND')),
    framing_left     int         not null default 0,
    framing_right    int         not null default 0,
    reasons          text,       -- eine Begründung pro Zeile, z.B. «wertend: «skandal…»»
    scored_at        timestamptz not null default now()
);
