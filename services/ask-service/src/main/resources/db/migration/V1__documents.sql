create extension if not exists vector;

create table document (
    id         text primary key,
    version    bigint      not null,
    title      text        not null,
    source     text        not null,
    updated_at timestamptz not null
);

create table chunk (
    document_id text        not null references document (id) on delete cascade,
    position    int         not null,
    text        text        not null,
    embedding   vector(384) not null,
    primary key (document_id, position)
);

create index chunk_embedding_idx on chunk using hnsw (embedding vector_cosine_ops);
