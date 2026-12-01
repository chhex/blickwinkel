-- Gutachter (Strategie-Pattern): article_score hält jetzt eine Bewertung pro Artikel UND
-- Gutachter. «regeln» ist die bisherige Stufe 1 (language-rules.yml), weitere Gutachter
-- (z.B. «anthropic») kommen dazu. judge_version: Fingerabdruck der Regeln bzw. Modell-ID.
alter table article_score rename column rules_version to judge_version;
alter table article_score add column judge text not null default 'regeln';
alter table article_score alter column judge drop default;
alter table article_score drop constraint article_score_pkey;
alter table article_score add primary key (article_id, judge);

-- Kriterien, die nur manche Gutachter liefern; null = «kann dieser Gutachter nicht».
alter table article_score
    add column objectivity     int check (objectivity between 1 and 5), -- 1 einseitig … 5 ausgewogen
    add column opinion_as_news boolean,  -- Meinung als Nachricht getarnt
    add column one_sided       boolean;  -- nur eine Seite kommt zu Wort

-- Ein Lauf eines bezahlten Gutachters (Probelauf oder später Batch), mit Verbrauch.
create table judge_run (
    id            bigserial   primary key,
    judge         text        not null,
    judge_version text        not null,
    started_at    timestamptz not null default now(),
    articles      int         not null,
    input_tokens  bigint      not null default 0,
    output_tokens bigint      not null default 0,
    cost_usd      numeric(12, 6) not null default 0,
    error         text
);

alter table article_score add column run_id bigint references judge_run (id) on delete set null;
create index article_score_run_idx on article_score (run_id) where run_id is not null;
