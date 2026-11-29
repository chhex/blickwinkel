-- 1. Besitzer einer Quelle (Konzern, Stiftung, Staat), aus sources.yml.
alter table source add column owner text;

-- 2. Übernommene Artikel: copy_of zeigt auf den früheren Artikel einer anderen Quelle in
--    derselben Story mit (fast) gleichem Titel. Agenturmeldungen und Mantelteile sind so
--    erkennbar; eine Quelle ohne eigenen Artikel in einer Story ist dort keine eigene Stimme.
--    Gesetzt von ClusteringService (Schwellwert blickwinkel.clustering.copy-title-similarity).
alter table article add column copy_of bigint references article (id) on delete set null;
create index article_copy_of_idx on article (copy_of);

-- 3. Einmalig für die bestehenden Daten nachrechnen, mit demselben Kriterium (0.9) wie im Code:
--    der früheste frühere Artikel einer anderen Quelle mit Titel-Trigramm-Ähnlichkeit >= 0.9.
with calc as (
    select a.id,
           (select o.id
            from article o
            where o.story_id = a.story_id
              and o.source_id <> a.source_id
              and (coalesce(o.published_at, o.fetched_at), o.id) < (coalesce(a.published_at, a.fetched_at), a.id)
              and similarity(blickwinkel_norm(o.title), blickwinkel_norm(a.title)) >= 0.9
            order by coalesce(o.published_at, o.fetched_at), o.id
            limit 1) as copy_of
    from article a
    where a.story_id is not null
)
update article a
set copy_of = calc.copy_of
from calc
where a.id = calc.id
  and calc.copy_of is not null;
