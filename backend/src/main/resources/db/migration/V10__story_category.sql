-- Rubrik und Sensibilität pro Story (Kategorisierer, z.B. ein Sprachmodell). Eine Zeile pro
-- Story; wechselt der Kategorisierer oder sein Modell (version), wird neu kategorisiert.
-- article_count: Grösse der Story beim Kategorisieren; wächst sie stark, wird neu kategorisiert.
create table story_category (
    story_id       bigint      primary key references story (id) on delete cascade,
    categorizer    text        not null,
    version        text        not null,
    rubric         text        not null check (rubric in ('politik', 'wirtschaft', 'gesellschaft', 'sport',
                                                           'kultur', 'wissenschaft', 'unglueck', 'vermischtes')),
    sensitive      boolean     not null,
    reason         text,
    article_count  int         not null,
    run_id         bigint      references judge_run (id) on delete set null,
    categorized_at timestamptz not null default now()
);

create index story_category_rubric_idx on story_category (rubric);
